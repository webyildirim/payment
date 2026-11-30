# ADR-0010: The value of a payment in a default currency

Status: accepted
Date: 2026-11-30

## Context

A merchant that takes payments in several currencies needs one number to add up. The 2024 backlog described it: a column with the amount in a default currency, filled from daily rates from a central bank, with the default currency set in the environment, and a rule that the default could never change once a payment existed. Issue 17 is that item, and ADR-0007 to ADR-0009 are the reason it can be done now: the service has a clock, a scheduler, ports and adapters, and an integration test that runs against a real database.

## Decision

1. Every payment is stored with, when a rate was available: `default_currency`, `amount_in_default`, `fx_rate` and `fx_rate_date`. They are shown as `defaultCurrency`, `amountInDefault`, `fxRate` and `fxRateDate`. It is a figure for reporting. The charge is always in the payment's own currency.
2. It is a **snapshot**. The conversion is computed when the payment is created, with the rates the service has at that moment, and never recomputed. The figure a merchant saw that day stays the figure. A replay of a create request returns the stored payment, conversion included.
3. A payment **never fails because of a rate**. With no rates yet, rates that are too old, or a currency the rates do not cover, the payment is created without a conversion (the four fields are null) and the outcome is counted in `payment.fx.conversion{result=unavailable}`. Rates are reporting data; they must not stop money from moving.
4. Rates come through a port, `RateSource`. The production adapter reads the European Central Bank's daily file. A sandbox adapter with round fixed rates is used in dev and in tests, so nothing needs the network.
5. Rates are kept in memory and refreshed every `payment.fx.refresh-interval` (6 hours); the first refresh comes two seconds after start so a slow bank never delays the service. A failed refresh keeps the old rates and is counted in `payment.fx.refresh{result=failure}`. Rates older than `payment.fx.max-age` (4 days: the bank publishes on working days, a weekend is three days, plus one day of slack) are not used.
6. The default currency is `payment.fx.default-currency` (EUR by default). The bank publishes rates against the euro, so any other default currency is reached through the euro: 10.00 GBP in USD is `10.00 x (rate of USD / rate of GBP)`.
7. The **rate is rounded first** (twelve decimals) and the amount is computed from the rounded rate, then rounded half to even to the currency's own scale. Two stored figures that agree: amount times rate gives the converted amount again, so anyone can check one against the other.
8. The four columns are all set or all null, enforced by a check constraint.
9. The ECB file is parsed as untrusted input: no DOCTYPE at all, no external entities, a size limit and timeouts.

## What I changed from the 2024 idea

- **Changing the default currency is allowed.** The 2024 text forbade it once a payment existed, because the column had no currency next to it. Here the currency is stored on every row, so old rows keep the currency they were converted into, and new rows use the new one. A report that mixes the two has to filter on `default_currency`.
- **No Quartz and no LRU cache.** The scheduler is the one the service already has, and a map of 30 rates does not need an eviction policy.

## Why not

- Not recomputing at read time. A figure that changes when you read it twice is not something to put on a ledger, even a reporting one.
- Not failing the payment when there is no rate. See 3.
- Not a backfill of old payments. They were created without rates; guessing a rate for them would invent history.
- Not a second source of rates. One source behind a port is enough; a second adapter is an afternoon when someone needs it.

## How it is tested

- `ExchangeRatesTest`: euro in, a default currency other than the euro, rounding half to even, rate and amount agreeing, a currency the rates do not cover, before the first refresh, the age limit (4 days allowed, 5 not), a failed refresh keeping the old rates, the counters. I made the rounding half up, and I removed the age check, and watched the matching test fail each time.
- `EcbRateSourceTest`: reads the real shape of the ECB file, refuses a file with a DOCTYPE, files that make no sense, and a file over the size limit; reads the file over HTTP from a local server and turns a bad status or no connection into an error. The JDK's secure processing already stops an external entity, so one test checks a harmless internal entity instead: that one only the DOCTYPE ban refuses, and I removed the ban and watched it fail.
- `PaymentServiceTest`, `PostgresPaymentRepositoryIT`, `PaymentResourceIT`: the conversion is stored, comes back and survives a replay; a payment without a rate is still created; the database refuses a half written conversion.

## Costs

- The first seconds after a restart have no rates, so payments created in them have no conversion. They are not fixed afterwards.
- Rates are per replica, each fetches on its own. Two replicas can differ for a few seconds around the bank's publication time.
- The ECB covers about 30 currencies. A payment in another currency has no conversion.
- I had not run this against the real ECB file when I wrote this. Update, same day: I started the service in `docker compose` and it fetched the real file (29 currencies, published that day), converted 100.00 USD to 91.79 EUR, and counted the one payment created in the first two seconds, before the first refresh, as `unavailable`.
