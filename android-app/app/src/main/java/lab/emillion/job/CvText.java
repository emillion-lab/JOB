package lab.emillion.job;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** A .docx is a zip; its words stand in word/document.xml. No Android classes: runs in a JVM test. */
final class CvText {
    private CvText() { }

    static String docx(InputStream file) throws IOException {
        try (ZipInputStream zip = new ZipInputStream(file)) {
            for (ZipEntry e; (e = zip.getNextEntry()) != null; ) {
                if (!e.getName().equals("word/document.xml")) continue;
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buffer = new byte[16384];
                for (int n; (n = zip.read(buffer)) > 0; ) { out.write(buffer, 0, n); if (out.size() > 20_000_000) throw new IOException("too big"); }
                return words(new String(out.toByteArray(), StandardCharsets.UTF_8));
            }
        }
        throw new IOException("not a Word file");
    }

    static String words(String xml) {
        return xml.replaceAll("(?s)<w:(instrText|delText)[^>]*>.*?</w:\\1>", "").replaceAll("</w:p>|<w:br[^>]*>|</w:tr>", "\n").replaceAll("<w:tab[^>]*/>|</w:tc>", " ").replaceAll("<[^>]+>", "")
            .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&").trim();
    }
}
