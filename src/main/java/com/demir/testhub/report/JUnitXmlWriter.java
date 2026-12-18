package com.demir.testhub.report;

import com.demir.testhub.report.JUnitReport.Case;
import com.demir.testhub.report.JUnitReport.Outcome;
import com.demir.testhub.report.JUnitReport.Suite;

import javax.xml.stream.XMLOutputFactory;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamWriter;
import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * JUnitReport'u XML'e yazar.
 *
 * XMLStreamWriter (JDK'nın içinde, ek kütüphane yok): etiketleri sırayla yazar, özel karakterleri (&lt; &amp; ") kendisi
 * kaçışlar. Metni elle birleştirseydik yanıtta geçen bir "<" işareti raporu bozardı.
 */
final class JUnitXmlWriter {

    private JUnitXmlWriter() {
    }

    static byte[] write(JUnitReport report) {
        var out = new ByteArrayOutputStream();
        try {
            XMLStreamWriter xml = XMLOutputFactory.newFactory().createXMLStreamWriter(out, "UTF-8");
            xml.writeStartDocument("UTF-8", "1.0");
            xml.writeStartElement("testsuites");
            attribute(xml, "name", report.name());
            counts(xml, report.suites().stream().flatMap(s -> s.cases().stream()).toList());
            attribute(xml, "time", seconds(report.durationMs()));
            for (Suite suite : report.suites()) {
                suite(xml, suite);
            }
            xml.writeEndElement();
            xml.writeEndDocument();
            xml.close();
        } catch (XMLStreamException e) {
            // Belleğe yazıyoruz; dosya/ağ hatası olamaz. Olursa bu bir programlama hatasıdır.
            throw new IllegalStateException("JUnit raporu yazılamadı", e);
        }
        return out.toByteArray();
    }

    private static void suite(XMLStreamWriter xml, Suite suite) throws XMLStreamException {
        xml.writeStartElement("testsuite");
        attribute(xml, "name", suite.name());
        counts(xml, suite.cases());
        attribute(xml, "time", seconds(suite.durationMs()));
        attribute(xml, "timestamp", suite.startedAt().toString());
        if (!suite.properties().isEmpty()) {
            xml.writeStartElement("properties");
            for (Map.Entry<String, String> property : suite.properties().entrySet()) {
                xml.writeEmptyElement("property");
                attribute(xml, "name", property.getKey());
                attribute(xml, "value", property.getValue());
            }
            xml.writeEndElement();
        }
        for (Case testCase : suite.cases()) {
            testCase(xml, testCase);
        }
        if (suite.note() != null) {
            xml.writeStartElement("system-out");
            xml.writeCharacters(clean(suite.note()));
            xml.writeEndElement();
        }
        xml.writeEndElement();
    }

    private static void testCase(XMLStreamWriter xml, Case testCase) throws XMLStreamException {
        xml.writeStartElement("testcase");
        attribute(xml, "classname", testCase.className());
        attribute(xml, "name", testCase.name());
        attribute(xml, "time", seconds(testCase.durationMs()));
        String element = switch (testCase.outcome()) {
            case PASSED -> null;
            case FAILED -> "failure";
            case ERROR -> "error";
            case SKIPPED -> "skipped";
        };
        if (element != null) {
            xml.writeStartElement(element);
            attribute(xml, "message", testCase.message() == null ? "" : testCase.message());
            if (testCase.details() != null) {
                xml.writeCharacters(clean(testCase.details()));
            }
            xml.writeEndElement();
        }
        xml.writeEndElement();
    }

    private static void counts(XMLStreamWriter xml, List<Case> cases) throws XMLStreamException {
        attribute(xml, "tests", String.valueOf(cases.size()));
        attribute(xml, "failures", count(cases, Outcome.FAILED));
        attribute(xml, "errors", count(cases, Outcome.ERROR));
        attribute(xml, "skipped", count(cases, Outcome.SKIPPED));
    }

    private static String count(List<Case> cases, Outcome outcome) {
        return String.valueOf(cases.stream().filter(c -> c.outcome() == outcome).count());
    }

    private static void attribute(XMLStreamWriter xml, String name, String value) throws XMLStreamException {
        xml.writeAttribute(name, clean(value));
    }

    /** Saniye, noktalı ("1.250"). Locale.ROOT: Türkçe sunucuda "1,250" yazılmasın. */
    private static String seconds(long ms) {
        return String.format(Locale.ROOT, "%.3f", ms / 1000.0);
    }

    /**
     * XML 1.0'da hiç yazılamayan karakterleri (ör. \u0000, yanıttan gelmiş olabilir) "�" yapar. Kaçışlamak yetmez:
     * &#0; de geçersizdir ve tek bir böyle karakter bütün raporu okunmaz kılar.
     */
    private static String clean(String text) {
        return new String(text.codePoints().map(c -> isAllowed(c) ? c : 0xFFFD).toArray(), 0,
                (int) text.codePoints().count());
    }

    private static boolean isAllowed(int c) {
        return c == '\t' || c == '\n' || c == '\r' || (c >= 0x20 && c <= 0xD7FF) || (c >= 0xE000 && c <= 0xFFFD)
                || c >= 0x10000;
    }
}
