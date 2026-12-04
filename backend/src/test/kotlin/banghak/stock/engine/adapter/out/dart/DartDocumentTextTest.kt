package banghak.stock.engine.adapter.out.dart

import java.nio.charset.Charset
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/** 학습 테스트로 기록한 두 가지 원문 모양(금융감독원 전용 XML, 거래소 HTML)을 옮긴 조각으로 검증함. */
class DartDocumentTextTest {
    @Test
    @DisplayName("전용 XML은 SECTION-1마다 절로 나누고 첫 TITLE을 절 제목으로 삼으며, 표의 칸은 막대로 줄은 줄바꿈으로 나눔")
    fun splitsDartXmlIntoSections() {
        val sections = DartDocumentText.sectionsOf(DART_XML, TablePolicy.KEEP_ALL)

        assertThat(sections.map { it.title }).containsExactly("주요사항보고서 / 거래소 신고의무 사항", "유상증자 결정")
        assertThat(sections[1].text)
            .isEqualTo(
                "1. 신주의 종류와 수 | 보통주식 (주) | 8,100,000\n" +
                    "6. 신주 발행가액 | 보통주식 (원) | 1,816\n\n" +
                    "제3자배정 대상자는 A&B 투자조합임."
            )
    }

    @Test
    @DisplayName("거래소 HTML은 제목 없는 절 하나가 되고, 스타일·주석·빈 칸은 글에 남지 않음")
    fun readsExchangeHtmlAsOneSection() {
        val section = DartDocumentText.sectionsOf(EXCHANGE_HTML, TablePolicy.KEEP_ALL).single()

        assertThat(section.title).isEmpty()
        assertThat(section.text)
            .isEqualTo(
                "소송 등의 제기ㆍ신청(일정금액 이상의 청구)\n\n" +
                    "1. 사건의 명칭 | 손해배상(기) | 서울중앙지방법원\n" +
                    "2. 원고ㆍ신청인 | 주식회사 가나\n" +
                    "3. 청구내용 | 금 1,000,000,000원을 지급하라.\n다 갚는 날까지 이자를 지급하라."
            )
    }

    @Test
    @DisplayName("숫자 표를 빼는 정책이면 숫자 칸이 정확히 60%인 다섯 줄 표를 빼고, 줄이 넷이거나 숫자 칸이 그보다 적은 표는 둠")
    fun dropsNumericTablesOnlyWhenAsked() {
        val numeric =
            table(
                (1..5).map { listOf("매출액", "10$it", "2,0$it", "(3.5)", "-") }.flatten().chunked(5)
            )
        val short = table((1..4).map { listOf("자산", "1", "2") })
        val wordy = table((1..5).map { listOf("회사", "소재지", "업종", "1", "2") })
        val markup = "<SECTION-1><TITLE>재무</TITLE>" + numeric + short + wordy + "</SECTION-1>"

        val dropped = DartDocumentText.sectionsOf(markup, TablePolicy.DROP_NUMERIC).single().text
        val kept = DartDocumentText.sectionsOf(markup, TablePolicy.KEEP_ALL).single().text

        assertThat(dropped).doesNotContain("매출액").contains("자산 | 1 | 2").contains("회사 | 소재지")
        assertThat(kept).contains("매출액").contains("자산 | 1 | 2")
    }

    @Test
    @DisplayName("글이 없는 절은 빼고, 글자 참조(&amp;·&#49;)는 글자로 바꿈")
    fun skipsEmptySectionsAndUnescapes() {
        val markup =
            "<SECTION-1><TITLE>표지</TITLE><P></P></SECTION-1>" +
                "<SECTION-1><P>R&amp;D 투자 &#49;건&nbsp;&lt;확정&gt;</P></SECTION-1>"

        val section = DartDocumentText.sectionsOf(markup, TablePolicy.KEEP_ALL).last()

        assertThat(section.title).isEmpty()
        assertThat(section.text).isEqualTo("R&D 투자 1건 <확정>")
    }

    @Test
    @DisplayName("UTF-8로 풀리면 UTF-8로, 풀리지 않으면 EUC-KR로 읽음")
    fun decodesBothCharsets() {
        val text = "<P>배당기준일</P>"

        assertThat(DartDocumentText.decode(text.toByteArray(Charsets.UTF_8))).isEqualTo(text)
        assertThat(DartDocumentText.decode(text.toByteArray(Charset.forName("EUC-KR"))))
            .isEqualTo(text)
    }

    private fun table(rows: List<List<String>>): String =
        rows.joinToString("", "<TABLE><TBODY>", "</TBODY></TABLE>") { row ->
            row.joinToString("", "<TR>", "</TR>") { "<TD>$it</TD>" }
        }

    companion object {
        private val DART_XML =
            """
            <?xml version="1.0" encoding="utf-8"?>
            <DOCUMENT xsi:noNamespaceSchemaLocation="dart4.xsd">
            <DOCUMENT-NAME ACODE="11306">주요사항보고서(유상증자결정)</DOCUMENT-NAME>
            <BODY>
            <LIBRARY>
            <SECTION-1 ACLASS="MANDATORY">
            <TITLE ATOC="Y">주요사항보고서 / 거래소 신고의무 사항</TITLE>
            <TABLE><TBODY>
            <TR><TD COLSPAN="3"></TD></TR>
            <TR><TD>회     사     명  :</TD><TD COLSPAN="2">가나전자 주식회사</TD></TR>
            </TBODY></TABLE>
            <P></P>
            <PGBRK></PGBRK>
            </SECTION-1>
            </LIBRARY>
            <SECTION-1 ACLASS="MANDATORY">
            <TITLE ATOC="Y" ENG="Decision on Paid-In Capital Increase">유상증자 결정</TITLE>
            <P></P>
            <TABLE-GROUP ACLASS="CST_CNT">
            <TABLE ACLASS="EXTRACTION"><COLGROUP><COL WIDTH="160"></COL></COLGROUP>
            <TBODY>
            <TR><TD>1. 신주의 종류와 수</TD><TD>보통주식 (주)</TD><TE ACODE="NSTK_OSTK_CNT">8,100,000</TE></TR>
            <TR><TD>6. 신주 발행가액</TD><TD>보통주식 (원)</TD><TE>1,816</TE></TR>
            </TBODY></TABLE>
            </TABLE-GROUP>
            <P>제3자배정 대상자는 A&amp;B
            투자조합임.</P>
            </SECTION-1>
            </BODY>
            </DOCUMENT>
            """
                .trimIndent()

        private val EXCHANGE_HTML =
            """
            <html><head>
            <meta content="text/html; charset=euc-kr" http-equiv="Content-Type">
            <STYLE> .xforms * { font-family: 돋움체;} </STYLE>
            <title></title></head>
            <body><!-- 서식 번호 12 -->
            <div class="xforms_title">소송 등의 제기ㆍ신청(일정금액 이상의 청구)</div>
            <table><tbody>
            <tr><td><span>1. 사건의 명칭</span></td><td><span>손해배상(기)</span></td><td>서울중앙지방법원</td></tr>
            <tr><td><span>2. 원고ㆍ신청인</span></td><td colspan="2"><span>주식회사 가나</span></td></tr>
            <tr><td>3. 청구내용</td><td colspan="2">금 1,000,000,000원을 지급하라.<br>다 갚는 날까지&nbsp;이자를 지급하라.</td></tr>
            <tr><td></td><td></td><td></td></tr>
            </tbody></table>
            </body></html>
            """
                .trimIndent()
    }
}
