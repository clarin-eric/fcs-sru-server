package eu.clarin.sru.server;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.stream.XMLOutputFactory;

import com.ctc.wstx.stax.WstxOutputFactory;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

class SRUXMLStreamWriterTest {
    @ParameterizedTest
    @CsvSource({
        "JDK, sru, http://www.loc.gov/zing/srw/",
        "JDK, sruResponse, http://docs.oasis-open.org/ns/search-ws/sruResponse",
        "Woodstox, sru, http://www.loc.gov/zing/srw/",
        "Woodstox, sruResponse, http://docs.oasis-open.org/ns/search-ws/sruResponse"
    })
    void stringEscapingOnlyAppliesToRecordPayload(String provider, String prefix,
            String namespace) throws Exception {
        XMLOutputFactory factory = "JDK".equals(provider)
                ? XMLOutputFactory.newDefaultFactory() : new WstxOutputFactory();
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        SRUXMLStreamWriter writer = new SRUXMLStreamWriter(output, factory,
                SRURecordXmlEscaping.STRING, 0);
        writer.writeStartDocument();
        writer.writeStartElement(prefix, "records", namespace);
        writer.writeNamespace(prefix, namespace);
        for (int i = 0; i < 2; i++) {
            writer.writeStartElement(prefix, "record", namespace);
            writer.writeStartElement(prefix, "recordData", namespace);
            writer.startRecord();
            writer.writeStartElement("item");
            writer.writeCharacters("A & B " + i);
            writer.writeEndElement();
            // Exercise both Writer slice overloads with a non-zero offset.
            writer.flush();
            writer.getWriter().write("!<b>".toCharArray(), 1, 3);
            writer.getWriter().write("!</b>", 1, 4);
            writer.endRecord();
            writer.writeEndElement();
            writer.writeEndElement();
        }
        writer.writeEndElement();
        writer.writeEndDocument();
        writer.flush();
        writer.close();

        DocumentBuilderFactory parser = DocumentBuilderFactory.newInstance();
        parser.setNamespaceAware(true);
        NodeList records = parser.newDocumentBuilder()
                .parse(new ByteArrayInputStream(output.toByteArray()))
                .getElementsByTagNameNS(namespace, "recordData");
        assertEquals(2, records.getLength());
        for (int i = 0; i < records.getLength(); i++) {
            Node record = records.item(i);
            assertEquals(Node.TEXT_NODE, record.getFirstChild().getNodeType());
            assertEquals("<item>A &amp; B " + i + "</item><b></b>", record.getTextContent());
        }
    }
}
