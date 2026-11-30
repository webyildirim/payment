package com.webyildirim.payment.adapter.out.rates;

import com.webyildirim.payment.application.RateTable;
import com.webyildirim.payment.application.port.RateSource;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Currency;
import java.util.HashMap;
import java.util.Map;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

/**
 * Reads the European Central Bank's daily reference rates, a small XML file that gives, for every currency,
 * how many units one euro buys. The file is published on working days around 16:00 CET.
 *
 * <p>It is a file from the internet, so it is parsed as untrusted input: no DOCTYPE at all, no external
 * entities, a size limit, and timeouts on the request.
 */
public class EcbRateSource implements RateSource {

    static final int MAX_BYTES = 200_000;

    private final URI url;
    private final HttpClient http;

    public EcbRateSource(URI url) {
        this(url, HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());
    }

    EcbRateSource(URI url, HttpClient http) {
        this.url = url;
        this.http = http;
    }

    @Override
    public RateTable fetch() {
        byte[] body;
        try {
            HttpResponse<byte[]> response = http.send(
                    HttpRequest.newBuilder(url).timeout(Duration.ofSeconds(10)).GET().build(),
                    HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() != 200) {
                throw new RateSourceException("The rate file answered HTTP " + response.statusCode());
            }
            body = response.body();
        } catch (IOException e) {
            throw new RateSourceException("Could not fetch the rate file: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RateSourceException("Interrupted while fetching the rate file", e);
        }
        return parse(body);
    }

    static RateTable parse(byte[] xml) {
        if (xml.length > MAX_BYTES) {
            throw new RateSourceException("The rate file is " + xml.length + " bytes, more than the " + MAX_BYTES + " allowed");
        }
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            Element root = factory.newDocumentBuilder().parse(new ByteArrayInputStream(xml)).getDocumentElement();
            return findRates(root);
        } catch (ParserConfigurationException | SAXException | IOException e) {
            throw new RateSourceException("The rate file is not valid XML: " + e.getMessage(), e);
        }
    }

    /** The file nests {@code <Cube time="...">} with one {@code <Cube currency="USD" rate="1.1"/>} per currency. */
    private static RateTable findRates(Element root) {
        NodeList cubes = root.getElementsByTagName("Cube");
        LocalDate date = null;
        Map<Currency, BigDecimal> rates = new HashMap<>();
        for (int i = 0; i < cubes.getLength(); i++) {
            Node node = cubes.item(i);
            if (!(node instanceof Element cube)) {
                continue;
            }
            if (cube.hasAttribute("time")) {
                try {
                    date = LocalDate.parse(cube.getAttribute("time"));
                } catch (DateTimeParseException e) {
                    throw new RateSourceException("The rate file has a date that is not a date: " + cube.getAttribute("time"), e);
                }
            } else if (cube.hasAttribute("currency") && cube.hasAttribute("rate")) {
                addRate(rates, cube.getAttribute("currency"), cube.getAttribute("rate"));
            }
        }
        if (date == null || rates.isEmpty()) {
            throw new RateSourceException("The rate file has no date or no rates");
        }
        return new RateTable(date, rates);
    }

    private static void addRate(Map<Currency, BigDecimal> rates, String code, String value) {
        Currency currency;
        BigDecimal rate;
        try {
            currency = Currency.getInstance(code);
            rate = new BigDecimal(value);
        } catch (IllegalArgumentException e) {
            throw new RateSourceException("The rate file has an entry that makes no sense: " + code + " " + value, e);
        }
        if (rate.signum() <= 0) {
            throw new RateSourceException("The rate file has a rate that is not above zero: " + code + " " + value);
        }
        rates.put(currency, rate);
    }
}
