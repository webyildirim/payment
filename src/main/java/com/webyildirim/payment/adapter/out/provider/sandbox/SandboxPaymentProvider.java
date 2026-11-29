package com.webyildirim.payment.adapter.out.provider.sandbox;

import com.webyildirim.payment.application.port.PaymentProvider;
import com.webyildirim.payment.application.port.ProviderUnavailableException;
import com.webyildirim.payment.domain.PaymentId;
import jakarta.enterprise.context.ApplicationScoped;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A fake card processor that lives in memory. It behaves like a real one in the ways that matter
 * for this service: it is idempotent per payment id, it can say no, and it can fail to answer.
 * It forgets everything on restart and is not shared between replicas. It is for local runs and tests.
 *
 * <p>The card token decides what happens, the way provider test cards do:
 * <ul>
 *   <li>{@code tok_decline}: the charge is rejected with {@code card_declined}.</li>
 *   <li>{@code tok_unavailable}: the provider never answers. The payment stays PENDING.</li>
 *   <li>{@code tok_flaky}: the first call for a payment gets no answer, the retry is approved.</li>
 *   <li>{@code tok_refund_reject}: the charge is approved, a refund is rejected.</li>
 *   <li>anything else: approved.</li>
 * </ul>
 */
@ApplicationScoped
public class SandboxPaymentProvider implements PaymentProvider {

    private final Map<PaymentId, Outcome> charges = new ConcurrentHashMap<>();
    private final Map<PaymentId, Outcome> refunds = new ConcurrentHashMap<>();
    private final Map<PaymentId, String> tokens = new ConcurrentHashMap<>();
    private final Map<PaymentId, AtomicInteger> calls = new ConcurrentHashMap<>();

    @Override
    public Outcome charge(ChargeRequest request) {
        int call = calls.computeIfAbsent(request.paymentId(), id -> new AtomicInteger()).incrementAndGet();
        String token = request.paymentMethodToken();
        if (token.equals("tok_unavailable") || (token.equals("tok_flaky") && call == 1)) {
            throw new ProviderUnavailableException("sandbox: no answer for " + request.paymentId());
        }
        tokens.put(request.paymentId(), token);
        // computeIfAbsent: a retry of a charge that already went through gets the same answer back.
        return charges.computeIfAbsent(request.paymentId(), id -> token.equals("tok_decline")
                ? new Outcome.Rejected("card_declined")
                : new Outcome.Approved("sbx_ch_" + id.value().toString().substring(0, 8)));
    }

    @Override
    public Outcome refund(RefundRequest request) {
        if (!(charges.get(request.paymentId()) instanceof Outcome.Approved)) {
            return new Outcome.Rejected("no_approved_charge");
        }
        return refunds.computeIfAbsent(request.paymentId(), id -> "tok_refund_reject".equals(tokens.get(id))
                ? new Outcome.Rejected("refund_not_allowed")
                : new Outcome.Approved("sbx_re_" + id.value().toString().substring(0, 8)));
    }
}
