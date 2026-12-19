package com.jiaoyi.supervision;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

/** CSV 转义与公式注入防护的纯单元测试。 */
class CsvWriterTest {

    @Test
    void escapesSeparatorsQuotesLineBreaksAndFormulaPrefixes() {
        assertThat(CsvWriter.escape(null)).isEmpty();
        assertThat(CsvWriter.escape("plain")).isEqualTo("plain");
        assertThat(CsvWriter.escape("a,b")).isEqualTo("\"a,b\"");
        assertThat(CsvWriter.escape("a\"b")).isEqualTo("\"a\"\"b\"");
        assertThat(CsvWriter.escape("line1\r\nline2")).isEqualTo("\"line1\r\nline2\"");
        assertThat(CsvWriter.escape("=1+1")).isEqualTo("'=1+1");
        assertThat(CsvWriter.escape("+1")).isEqualTo("'+1");
        assertThat(CsvWriter.escape("-1")).isEqualTo("'-1");
        assertThat(CsvWriter.escape("@x")).isEqualTo("'@x");
        assertThat(CsvWriter.escape("\tfoo")).startsWith("'");
        assertThat(CsvWriter.escape("\nfoo")).isEqualTo("\"'\nfoo\"");
        assertThat(CsvWriter.escape("=SUM(1,1),\"x\"")).isEqualTo("\"'=SUM(1,1),\"\"x\"\"\"");
    }

    @Test
    void documentStartsWithUtf8BomAndUsesCrLfRows() {
        String doc = CsvWriter.document(List.of("名称", "说明"),
                List.of(List.of("=SUM(1,1),\"x\"", "多行\n文本")));
        assertThat(doc).startsWith("\uFEFF名称,说明\r\n");
        assertThat(doc).contains("\"'=SUM(1,1),\"\"x\"\"\",\"多行\n文本\"\r\n");
        assertThat(doc).endsWith("\r\n");
    }
}
