package banghak.stock.engine.adapter.out.persistence

import banghak.stock.core.domain.account.CredentialKind
import banghak.stock.core.domain.llm.LlmModel
import banghak.stock.core.domain.llm.LlmPurpose
import banghak.stock.core.domain.llm.LlmUsage
import banghak.stock.core.domain.llm.Sensitivity
import banghak.stock.core.domain.llm.TokenUsage
import banghak.stock.core.domain.trading.TradingFixtures
import banghak.stock.core.port.LlmRoutePort
import banghak.stock.core.port.LlmUsagePort
import banghak.stock.support.EngineDatabaseTest
import com.zaxxer.hikari.HikariDataSource
import java.time.Duration
import java.time.Instant
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate

/** LLM 경로를 저장된 순서대로 읽고, 사용 원장에 내용 없이 수치만 남김. */
class LlmPersistenceTest : EngineDatabaseTest() {
    @Autowired private lateinit var routes: LlmRoutePort
    @Autowired private lateinit var ledger: LlmUsagePort
    @Autowired private lateinit var engineWriteDataSource: HikariDataSource

    private val write by lazy { JdbcTemplate(engineWriteDataSource) }
    private val at = Instant.parse("2026-12-06T01:00:00Z")

    @BeforeEach
    fun clearTables() {
        write.update("delete from llm_route")
        write.update("delete from llm_usage")
    }

    @Test
    @DisplayName("경로를 저장된 순서대로 읽고, 정해 둔 경로가 없는 목적은 빈 목록을 돌려줌")
    fun readsChainInOrder() {
        route(
            "INSTALL",
            "DOCUMENT_DIGEST",
            "",
            """[{"provider":"OLLAMA","model":"local-a"},{"provider":"ANTHROPIC","model":"cloud-b"}]""",
        )

        assertThat(routes.chain(LlmPurpose.DOCUMENT_DIGEST, null))
            .containsExactly(
                LlmModel(CredentialKind.OLLAMA, "local-a"),
                LlmModel(CredentialKind.ANTHROPIC, "cloud-b"),
            )
        assertThat(routes.chain(LlmPurpose.MARKET_REPORT, null)).isEmpty()
    }

    @Test
    @DisplayName("페르소나 전용 경로가 있으면 그것을, 없으면 공통 경로를 돌려주고 디바이스별 경로는 읽지 않음")
    fun personaRouteWinsOverCommon() {
        route("INSTALL", "PERSONA_TURN", "", """[{"provider":"OPENAI","model":"common"}]""")
        route("INSTALL", "PERSONA_TURN", "p_value", """[{"provider":"ANTHROPIC","model":"own"}]""")
        route("d_other", "PERSONA_TURN", "", """[{"provider":"OLLAMA","model":"device"}]""")

        assertThat(routes.chain(LlmPurpose.PERSONA_TURN, "p_value"))
            .containsExactly(LlmModel(CredentialKind.ANTHROPIC, "own"))
        assertThat(routes.chain(LlmPurpose.PERSONA_TURN, "p_momentum"))
            .containsExactly(LlmModel(CredentialKind.OPENAI, "common"))
    }

    @Test
    @DisplayName("모르는 제공자와 LLM이 아닌 자격이 든 칸은 버림")
    fun dropsUnknownProviders() {
        route(
            "INSTALL",
            "TRANSLATE",
            "",
            """[{"provider":"NEW_ONE","model":"x"},{"provider":"DART","model":"y"},{"provider":"OLLAMA","model":"z"}]""",
        )

        assertThat(routes.chain(LlmPurpose.TRANSLATE, null))
            .containsExactly(LlmModel(CredentialKind.OLLAMA, "z"))
    }

    @Test
    @DisplayName("사용 원장에 사용자·목적·모델·토큰 수·걸린 시간·성공 여부를 한 줄로 남김")
    fun recordsUsage() {
        ledger.record(
            LlmUsage(
                TradingFixtures.user,
                LlmPurpose.SELL_DECISION,
                null,
                Sensitivity.PERSONAL,
                LlmModel(CredentialKind.OLLAMA, "local-a"),
                TokenUsage(120, 30, 100),
                Duration.ofMillis(2345),
                isSucceeded = true,
                occurredAt = at,
            )
        )

        val row = write.queryForMap("select * from llm_usage")
        assertThat(row["usage_id"].toString()).startsWith("lu_")
        assertThat(row["user_id"]).isEqualTo(TradingFixtures.user.value)
        assertThat(row["purpose"]).isEqualTo("SELL_DECISION")
        assertThat(row["provider"]).isEqualTo("OLLAMA")
        assertThat(row["model"]).isEqualTo("local-a")
        assertThat(listOf(row["input_tokens"], row["output_tokens"], row["cached_tokens"]))
            .containsExactly(120, 30, 100)
        assertThat(row["latency_ms"]).isEqualTo(2345)
        assertThat(row["success"]).isEqualTo(1)
        assertThat(row["sensitivity"]).isEqualTo("PERSONAL")
        assertThat(row["cost_amount"]).isNull()
    }

    private fun route(scope: String, purpose: String, personaId: String, chainJson: String) {
        write.update(
            "insert into llm_route (scope, purpose, persona_id, chain_json, updated_at) values (?, ?, ?, ?, ?)",
            scope,
            purpose,
            personaId,
            chainJson,
            at.toString(),
        )
    }
}
