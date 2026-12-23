import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;

import java.io.File;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;

public class GenerateSamples {

    public static void main(String[] args) throws Exception {
        Path samples = Path.of("samples");
        Files.createDirectories(samples);
        writePdf(samples.resolve("入职须知.pdf"));
        writeDocx(samples.resolve("项目里程碑.docx"));
        System.out.println("samples generated");
    }

    private static void writePdf(Path path) throws Exception {
        try (PDDocument document = new PDDocument()) {
            PDType0Font cjk = PDType0Font.load(document, new File("/usr/share/fonts/truetype/droid/DroidSansFallbackFull.ttf"));
            PDType0Font latin = PDType0Font.load(document, new File("/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf"));

            PDPage page1 = new PDPage();
            document.addPage(page1);
            try (PDPageContentStream stream = new PDPageContentStream(document, page1)) {
                writeLine(stream, cjk, latin, 60, 740, "星河科技入职须知");
                writeLine(stream, cjk, latin, 60, 712, "入职当天需携带身份证和学生证。");
                writeLine(stream, cjk, latin, 60, 688, "门禁卡在前台领取。");
                writeLine(stream, cjk, latin, 60, 664, "第一周完成安全培训。");
            }

            PDPage page2 = new PDPage();
            document.addPage(page2);
            try (PDPageContentStream stream = new PDPageContentStream(document, page2)) {
                writeLine(stream, cjk, latin, 60, 740, "办公地点：杭州市西湖区文三路 199 号。");
                writeLine(stream, cjk, latin, 60, 716, "报到时间：上午 9:30。");
            }
            document.save(path.toFile());
        }
    }

    private static void writeLine(
            PDPageContentStream stream,
            PDType0Font cjk,
            PDType0Font latin,
            float x,
            float y,
            String text
    ) throws Exception {
        stream.beginText();
        stream.newLineAtOffset(x, y);
        PDType0Font current = null;
        StringBuilder run = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            PDType0Font next = ch < 128 ? latin : cjk;
            if (current != null && next != current && !run.isEmpty()) {
                stream.setFont(current, 14);
                stream.showText(run.toString());
                run.setLength(0);
            }
            current = next;
            run.append(ch);
        }
        if (current != null && !run.isEmpty()) {
            stream.setFont(current, 14);
            stream.showText(run.toString());
        }
        stream.endText();
    }

    private static void writeDocx(Path path) throws Exception {
        try (XWPFDocument document = new XWPFDocument();
             OutputStream output = Files.newOutputStream(path)) {
            addParagraph(document, "知识库 Agent 项目里程碑");
            addParagraph(document, "需求评审：2026年2月20日");
            addParagraph(document, "开发完成：2026年3月10日");
            addParagraph(document, "验收日期：2026年3月15日");
            addParagraph(document, "技术栈：Java 21、Spring Boot、MySQL、Redis");
            document.write(output);
        }
    }

    private static void addParagraph(XWPFDocument document, String text) {
        XWPFParagraph paragraph = document.createParagraph();
        XWPFRun run = paragraph.createRun();
        run.setText(text);
        run.setFontFamily("Microsoft YaHei");
        run.setFontSize(12);
    }
}
