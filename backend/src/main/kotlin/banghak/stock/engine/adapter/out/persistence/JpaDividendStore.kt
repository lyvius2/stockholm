package banghak.stock.engine.adapter.out.persistence

import banghak.stock.core.domain.market.DividendAmount
import banghak.stock.core.domain.market.DividendDecision
import banghak.stock.core.domain.market.DividendKind
import banghak.stock.core.domain.money.Currency
import banghak.stock.core.port.DividendStorePort
import banghak.stock.engine.adapter.out.persistence.entity.KrDividendDecisionEntity
import banghak.stock.engine.adapter.out.persistence.repository.KrDividendDecisionRepository
import banghak.stock.shared.config.RuntimeProfiles
import java.time.Instant
import java.time.LocalDate
import org.springframework.context.annotation.Profile
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional

@Component
@Profile(RuntimeProfiles.ENGINE)
class JpaDividendStore(private val decisions: KrDividendDecisionRepository) : DividendStorePort {
    @Transactional(readOnly = true)
    override fun decisionsOf(corpCode: String): List<DividendDecision> =
        decisions.findByCorp(corpCode).map(::toDomain)

    @Transactional
    override fun save(corpCode: String, decision: DividendDecision, at: Instant) {
        if (!decisions.existsById(decision.receiptNo))
            decisions.save(toEntity(corpCode, decision, at))
    }

    private fun toEntity(corpCode: String, decision: DividendDecision, at: Instant) =
        KrDividendDecisionEntity(
            receiptNo = decision.receiptNo,
            corpCode = corpCode,
            receivedOn = decision.receivedOn.toString(),
            kind = decision.kind.name,
            recordDate = decision.recordDate?.toString(),
            payableOn = decision.payableOn?.toString(),
            commonPerShare = decision.commonPerShare?.amount,
            preferredPerShare = decision.preferredPerShare?.amount,
            currency = currencyOf(decision).name,
            firstSeenAt = at,
        )

    private fun toDomain(row: KrDividendDecisionEntity): DividendDecision {
        val currency = Currency.valueOf(row.currency)
        return DividendDecision(
            receiptNo = row.receiptNo,
            receivedOn = LocalDate.parse(row.receivedOn),
            kind = DividendKind.valueOf(row.kind),
            recordDate = row.recordDate?.let(LocalDate::parse),
            payableOn = row.payableOn?.let(LocalDate::parse),
            commonPerShare = row.commonPerShare?.let { DividendAmount(it, currency) },
            preferredPerShare = row.preferredPerShare?.let { DividendAmount(it, currency) },
        )
    }

    // 금액을 읽지 못한 결정도 저장하므로 통화가 없으면 원화로 적음(국내 공시의 금액 단위는 원)
    private fun currencyOf(decision: DividendDecision): Currency =
        (decision.commonPerShare ?: decision.preferredPerShare)?.currency ?: Currency.KRW
}
