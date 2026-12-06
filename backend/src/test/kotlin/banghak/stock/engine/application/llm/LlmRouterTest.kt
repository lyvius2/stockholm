package banghak.stock.engine.application.llm

import banghak.stock.core.domain.account.CredentialKind
import banghak.stock.core.domain.account.CredentialMeta
import banghak.stock.core.domain.account.CredentialStatus
import banghak.stock.core.domain.error.LlmUnavailableException
import banghak.stock.core.domain.identity.Ulid
import banghak.stock.core.domain.identity.UserId
import banghak.stock.core.domain.llm.LlmMessage
import banghak.stock.core.domain.llm.LlmModel
import banghak.stock.core.domain.llm.LlmPurpose
import banghak.stock.core.domain.llm.LlmRequest
import banghak.stock.core.domain.llm.LlmRole
import banghak.stock.core.domain.llm.RouteOutcome
import banghak.stock.core.domain.llm.Sensitivity
import banghak.stock.core.domain.llm.TokenUsage
import banghak.stock.core.domain.trading.TradingFixtures
import banghak.stock.support.MutableClock
import banghak.stock.support.fakes.MemoryCredentialMetaPort
import banghak.stock.support.fakes.RecordingLlmUsage
import banghak.stock.support.fakes.ScriptedLlmProvider
import java.time.Duration
import java.time.Instant
import java.util.concurrent.Semaphore
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

class LlmRouterTest {
    private val clock = MutableClock(Instant.parse("2026-12-06T01:00:00Z"))
    private val walter = TradingFixtures.user
    private val cloud = ScriptedLlmProvider(CredentialKind.ANTHROPIC, clock)
    private val cheap = ScriptedLlmProvider(CredentialKind.DEEPSEEK, clock)
    private val local = ScriptedLlmProvider(CredentialKind.OLLAMA, clock, Duration.ofSeconds(5))
    private val cloudModel = LlmModel(CredentialKind.ANTHROPIC, "cloud-model")
    private val cheapModel = LlmModel(CredentialKind.DEEPSEEK, "cheap-model")
    private val localModel = LlmModel(CredentialKind.OLLAMA, "local-model")
    private var chain = listOf(cloudModel, cheapModel, localModel)
    private val credentials = MemoryCredentialMetaPort()
    private val consented = mutableSetOf<Pair<UserId, CredentialKind>>()
    private val consentAsked = mutableListOf<CredentialKind>()
    private val ledger = RecordingLlmUsage()
    private val callSlots = Semaphore(2)
    private val router =
        LlmRouter(
            listOf(cloud, cheap, local),
            LlmGates(
                routes = { _, _ -> chain },
                credentials = credentials,
                consent = { userId, provider ->
                    consentAsked += provider
                    (userId to provider) in consented
                },
            ),
            ledger,
            callSlots,
            clock,
        )

    init {
        listOf(CredentialKind.ANTHROPIC, CredentialKind.DEEPSEEK, CredentialKind.OLLAMA)
            .forEach(::verify)
    }

    @Test
    @DisplayName("첫 경로가 답하면 그 답과 모델·토큰 수·걸린 시간을 돌려주고 원장에 한 줄을 적음")
    fun answersFromFirstRoute() {
        val response = router.complete(request())

        assertThat(response.text).isEqualTo("cloud-model의 답")
        assertThat(response.model).isEqualTo(cloudModel)
        assertThat(response.usage).isEqualTo(TokenUsage(120, 30))
        assertThat(response.latency).isEqualTo(Duration.ofSeconds(2))
        assertThat(response.routeTrace.map { it.outcome }).containsExactly(RouteOutcome.SUCCEEDED)
        val used = ledger.recorded.single()
        assertThat(used.userId).isEqualTo(walter)
        assertThat(used.isSucceeded).isTrue()
        assertThat(used.occurredAt).isEqualTo(clock.instant())
        assertThat(cheap.received).isEmpty()
    }

    @Test
    @DisplayName("앞 경로가 실패하면 다음 경로로 넘어가고 실패한 호출도 원장에 적음")
    fun fallsBackInOrder() {
        cloud.isFailing = true

        val response = router.complete(request())

        assertThat(response.model).isEqualTo(cheapModel)
        assertThat(response.routeTrace.map { it.model to it.outcome })
            .containsExactly(
                cloudModel to RouteOutcome.FAILED,
                cheapModel to RouteOutcome.SUCCEEDED,
            )
        assertThat(ledger.recorded.map { it.model to it.isSucceeded })
            .containsExactly(cloudModel to false, cheapModel to true)
        assertThat(ledger.recorded.first().tokens).isEqualTo(TokenUsage.NONE)
        assertThat(ledger.recorded.first().latency).isEqualTo(Duration.ofSeconds(2))
    }

    @Test
    @DisplayName("키가 검증되지 않은 제공자와 이 설치에 없는 제공자는 부르지 않고 건너뜀")
    fun skipsProvidersThatAreNotReady() {
        credentials.upsert(meta(CredentialKind.ANTHROPIC, CredentialStatus.REJECTED))
        verify(CredentialKind.OPENAI)
        chain = listOf(cloudModel, LlmModel(CredentialKind.OPENAI, "absent-model"), cheapModel)

        val response = router.complete(request())

        assertThat(response.routeTrace.map { it.outcome })
            .containsExactly(
                RouteOutcome.PROVIDER_NOT_READY,
                RouteOutcome.PROVIDER_NOT_READY,
                RouteOutcome.SUCCEEDED,
            )
        assertThat(cloud.received).isEmpty()
        assertThat(ledger.recorded).hasSize(1)
    }

    @Test
    @DisplayName("개인 자료가 든 요청은 허용된 제공자로만 가고, 허용된 제공자가 실패해도 허용되지 않은 제공자로 넘어가지 않음")
    fun personalDataNeverReachesUnconsentedProviders() {
        consented += walter to CredentialKind.OLLAMA
        local.isFailing = true

        assertThatThrownBy { router.complete(request(Sensitivity.PERSONAL)) }
            .isInstanceOf(LlmUnavailableException::class.java)

        assertThat(cloud.received).isEmpty()
        assertThat(cheap.received).isEmpty()
        assertThat(local.received).hasSize(1)
        assertThat(ledger.recorded.map { it.model }).containsExactly(localModel)
    }

    @Test
    @DisplayName("개인 자료 허용은 요청한 사용자의 것만 보고, 공개 자료 요청에는 허용을 묻지 않음")
    fun consentIsPerUserAndOnlyForPersonalRequests() {
        val jimin = UserId.from(Ulid.of(clock.instant(), ByteArray(10) { 7 }))
        consented += jimin to CredentialKind.ANTHROPIC

        assertThatThrownBy { router.complete(request(Sensitivity.PERSONAL)) }
            .isInstanceOf(LlmUnavailableException::class.java)
        assertThat(cloud.received).isEmpty()

        consentAsked.clear()
        router.complete(request())
        assertThat(consentAsked).isEmpty()
    }

    @Test
    @DisplayName("경로가 없거나 모두 실패하면 답 없이 예외를 던져 판단하지 않은 것으로 남김")
    fun throwsWhenNoRouteAnswers() {
        listOf(cloud, cheap, local).forEach { it.isFailing = true }
        assertThatThrownBy { router.complete(request(purpose = LlmPurpose.SURGE_CATALYST_CHECK)) }
            .isInstanceOf(LlmUnavailableException::class.java)
        assertThat(ledger.recorded).hasSize(3).noneMatch { it.isSucceeded }

        chain = emptyList()
        assertThatThrownBy { router.complete(request()) }
            .isInstanceOf(LlmUnavailableException::class.java)
    }

    @Test
    @DisplayName("성공하든 실패하든 동시 호출 자리를 돌려줌")
    fun releasesCallSlot() {
        cloud.isFailing = true

        router.complete(request())

        assertThat(callSlots.availablePermits()).isEqualTo(2)
    }

    private fun verify(kind: CredentialKind) =
        credentials.upsert(meta(kind, CredentialStatus.VERIFIED))

    private fun meta(kind: CredentialKind, status: CredentialStatus) =
        CredentialMeta(kind, null, status, null, clock.instant(), null)

    private fun request(
        sensitivity: Sensitivity = Sensitivity.PUBLIC,
        purpose: LlmPurpose = LlmPurpose.DOCUMENT_DIGEST,
    ) =
        LlmRequest(
            walter,
            purpose,
            listOf(LlmMessage(LlmRole.USER, "삼성전자의 최근 공시를 요약해 주세요")),
            sensitivity,
            clock.instant(),
        )
}
