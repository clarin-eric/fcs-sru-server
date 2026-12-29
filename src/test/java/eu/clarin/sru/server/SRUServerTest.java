package eu.clarin.sru.server;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Proxy;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamWriter;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.w3c.dom.Document;
import org.w3c.dom.Node;

import eu.clarin.sru.server.utils.SRUSearchEngineBase;
import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.WriteListener;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

class SRUServerTest {

    @ParameterizedTest
    @CsvSource({
        // version, total, start, page size, reported count, precision, next
        "1.1, -1, 1, 2, 2, , ",
        "1.2, -1, 5, 2, 6, , ",
        "1.2, -1, 1, 0, 0, , ",
        "2.0, -1, 5, 2, 6, minimum, ",
        "2.0, -1, 5, 0, 0, unknown, ",
        "2.0,  0, 1, 0, 0, , ",
        "2.0, 10, 5, 2, 10, estimate, 7",
        "2.0, -1, 2147483647, 2, 2147483648, minimum, ",
        "2.0, 2147483647, 2147483647, 1, 2147483647, estimate, "
    })
    void searchRetrieve(String version, int total, int start, int size,
            String count, String precision, String next) throws Exception {
        SRUServerConfig config = SRUServerConfig.parse(Map.of(
                SRUServerConfig.SRU_TRANSPORT, "http",
                SRUServerConfig.SRU_HOST, "localhost",
                SRUServerConfig.SRU_PORT, "80",
                SRUServerConfig.SRU_DATABASE, "books",
                SRUServerConfig.SRU_SUPPORTED_VERSION_MIN, "1.1",
                SRUServerConfig.SRU_SUPPORTED_VERSION_MAX, "2.0"),
                getClass().getResource("/endpoint-config.xml"));
        SRUSearchEngine engine = new SRUSearchEngineBase() {
            @Override
            public SRUSearchResultSet search(SRUServerConfig config,
                    SRURequest request, SRUDiagnosticList diagnostics) {
                return new SRUSearchResultSet(diagnostics) {
                    private int index;

                    public int getTotalRecordCount() { return total; }
                    public int getRecordCount() { return size; }
                    public boolean nextRecord() { return index++ < size; }
                    public String getRecordIdentifier() { return null; }

                    public String getRecordSchemaIdentifier() {
                        return "info:srw/schema/1/dc-v1.1";
                    }

                    public SRUResultCountPrecision getResultCountPrecision() {
                        return total > 0 ? SRUResultCountPrecision.ESTIMATE : null;
                    }

                    public void writeRecord(XMLStreamWriter out)
                            throws XMLStreamException {
                        out.writeEmptyElement("title");
                    }
                };
            }
        };
        SRUServer server = new SRUServer(config,
                new SRUQueryParserRegistry.Builder().build(), null, engine);
        Map<String, String> params = new HashMap<>();
        if (!version.equals("2.0")) {
            params.put("version", version);
            params.put("operation", "searchRetrieve");
        }
        params.put("query", "book");
        params.put("startRecord", Integer.toString(start));
        params.put("maximumRecords", "2");

        Document xml = handleRequest(server, params);
        assertEquals(count, text(xml, "numberOfRecords"));
        assertEquals(size, xml.getElementsByTagNameNS("*", "record").getLength());
        for (int i = 0; i < size; i++) {
            Node position = xml.getElementsByTagNameNS("*", "recordPosition").item(i);
            assertEquals(Long.toString((long) start + i), position.getTextContent());
        }
        assertEquals(next, text(xml, "nextRecordPosition"));
        assertEquals(precision == null ? null :
                "info:srw/vocabulary/resultCountPrecision/1/" + precision,
                text(xml, "resultCountPrecision"));
    }

    private static String text(Document xml, String name) {
        Node node = xml.getElementsByTagNameNS("*", name).item(0);
        return node != null ? node.getTextContent() : null;
    }

    private static Document handleRequest(SRUServer server,
            Map<String, String> params) throws Exception {
        ClassLoader loader = SRUServerTest.class.getClassLoader();
        HttpServletRequest request = (HttpServletRequest) Proxy.newProxyInstance(
                loader, new Class<?>[] { HttpServletRequest.class }, (p, m, args) -> {
                    switch (m.getName()) {
                    case "getParameterNames": return Collections.enumeration(params.keySet());
                    case "getParameter": return params.get(args[0]);
                    case "getHeader": return null;
                    case "isSecure": return false;
                    default: throw new AssertionError(m.getName());
                    }
                });

        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ServletOutputStream stream = new ServletOutputStream() {
            public void write(int b) { bytes.write(b); }
            public boolean isReady() { return true; }
            public void setWriteListener(WriteListener listener) { }
        };
        HttpServletResponse response = (HttpServletResponse) Proxy.newProxyInstance(
                loader, new Class<?>[] { HttpServletResponse.class }, (p, m, args) ->
                        m.getName().equals("getOutputStream") ? stream : null);
        server.handleRequest(request, response);

        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        return factory.newDocumentBuilder().parse(
                new ByteArrayInputStream(bytes.toByteArray()));
    }
}
