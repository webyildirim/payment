package com.webyildirim.payment.adapter.out.rates;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import com.webyildirim.payment.application.RateTable;
import com.webyildirim.payment.application.port.RateSource.RateSourceException;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Currency;
import org.junit.jupiter.api.Test;

class EcbRateSourceTest {

    /** The shape of https://www.ecb.europa.eu/stats/eurofxref/eurofxref-daily.xml, with fewer currencies. */
    private static final String ECB_FILE = """
            <?xml version="1.0" encoding="UTF-8"?>
            <gesmes:Envelope xmlns:gesmes="http://www.gesmes.org/xml/2002-08-01" xmlns="http://www.ecb.int/vocabulary/2002-08-01/eurofxref">
              <gesmes:subject>Reference rates</gesmes:subject>
              <gesmes:Sender><gesmes:name>European Central Bank</gesmes:name></gesmes:Sender>
              <Cube>
                <Cube time='2026-11-27'>
                  <Cube currency='USD' rate='1.1234'/>
                  <Cube currency='JPY' rate='171.50'/>
                  <Cube currency='GBP' rate='0.8412'/>
                </Cube>
              </Cube>
            </gesmes:Envelope>
            """;

    private static byte[] bytes(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void it_reads_the_date_and_every_rate() {
        RateTable table = EcbRateSource.parse(bytes(ECB_FILE));

        assertThat(table.date()).isEqualTo(LocalDate.of(2026, 11, 27));
        assertThat(table.perEuro()).hasSize(3)
                .containsEntry(Currency.getInstance("USD"), new BigDecimal("1.1234"))
                .containsEntry(Currency.getInstance("JPY"), new BigDecimal("171.50"));
    }

    @Test
    void a_file_with_a_doctype_is_refused_so_an_external_entity_is_never_read() {
        String attack = """
                <?xml version="1.0"?>
                <!DOCTYPE foo [<!ENTITY xxe SYSTEM "file:///etc/hostname">]>
                <Envelope><Cube><Cube time='2026-11-27'><Cube currency='USD' rate='&xxe;'/></Cube></Cube></Envelope>
                """;

        assertThatThrownBy(() -> EcbRateSource.parse(bytes(attack)))
                .isInstanceOf(RateSourceException.class)
                .hasMessageContaining("not valid XML");
    }

    @Test
    void any_doctype_is_refused_even_a_harmless_one() {
        // The JDK's secure processing already stops the external entity above, so that test alone cannot tell
        // whether the DOCTYPE ban is in place. This one can: an internal entity is allowed by secure processing,
        // and only the ban refuses it.
        String harmless = """
                <?xml version="1.0"?>
                <!DOCTYPE foo [<!ENTITY rate "1.1">]>
                <Envelope><Cube><Cube time='2026-11-27'><Cube currency='USD' rate='&rate;'/></Cube></Cube></Envelope>
                """;

        assertThatThrownBy(() -> EcbRateSource.parse(bytes(harmless))).isInstanceOf(RateSourceException.class);
    }

    @Test
    void files_that_make_no_sense_are_refused_not_half_read() {
        for (String broken : new String[] {
                "not xml at all",
                "<Envelope><Cube><Cube time='yesterday'><Cube currency='USD' rate='1.1'/></Cube></Cube></Envelope>",
                "<Envelope><Cube><Cube time='2026-11-27'><Cube currency='USD' rate='abc'/></Cube></Cube></Envelope>",
                "<Envelope><Cube><Cube time='2026-11-27'><Cube currency='USD' rate='-1'/></Cube></Cube></Envelope>",
                "<Envelope><Cube><Cube time='2026-11-27'><Cube currency='ZZZ' rate='1.1'/></Cube></Cube></Envelope>",
                "<Envelope><Cube><Cube time='2026-11-27'></Cube></Cube></Envelope>",
                "<Envelope><Cube><Cube currency='USD' rate='1.1'/></Cube></Envelope>"}) {
            assertThatThrownBy(() -> EcbRateSource.parse(bytes(broken)))
                    .as(broken)
                    .isInstanceOf(RateSourceException.class);
        }
    }

    @Test
    void a_file_over_the_size_limit_is_refused() {
        assertThatThrownBy(() -> EcbRateSource.parse(new byte[EcbRateSource.MAX_BYTES + 1]))
                .isInstanceOf(RateSourceException.class)
                .hasMessageContaining("more than");
    }

    @Test
    void fetch_reads_the_file_over_http_and_turns_a_bad_status_into_an_error() throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/ok", exchange -> {
            byte[] body = bytes(ECB_FILE);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.createContext("/down", exchange -> {
            exchange.sendResponseHeaders(503, -1);
            exchange.close();
        });
        server.start();
        try {
            String base = "http://" + server.getAddress().getHostString() + ":" + server.getAddress().getPort();

            assertThat(new EcbRateSource(URI.create(base + "/ok")).fetch().perEuro()).hasSize(3);
            assertThatThrownBy(() -> new EcbRateSource(URI.create(base + "/down")).fetch())
                    .isInstanceOf(RateSourceException.class).hasMessageContaining("503");
            assertThatThrownBy(() -> new EcbRateSource(URI.create("http://127.0.0.1:1/none")).fetch())
                    .isInstanceOf(RateSourceException.class);
        } finally {
            server.stop(0);
        }
    }
}
