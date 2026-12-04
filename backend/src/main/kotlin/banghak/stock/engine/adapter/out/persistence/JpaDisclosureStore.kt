package banghak.stock.engine.adapter.out.persistence

import banghak.stock.core.domain.knowledge.BodyStatus
import banghak.stock.core.domain.knowledge.DisclosureBodyRule
import banghak.stock.core.domain.knowledge.DisclosureCategory
import banghak.stock.core.domain.knowledge.KrDisclosure
import banghak.stock.core.domain.knowledge.KrDisclosureEntry
import banghak.stock.core.domain.market.Market
import banghak.stock.core.domain.market.Symbol
import banghak.stock.core.port.BodyBacklogQuery
import banghak.stock.core.port.DisclosureStorePort
import banghak.stock.engine.adapter.out.persistence.entity.KrDisclosureEntity
import banghak.stock.engine.adapter.out.persistence.repository.KrDisclosureRepository
import banghak.stock.shared.config.RuntimeProfiles
import java.time.Instant
import java.time.LocalDate
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Limit
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional

@Component
@Profile(RuntimeProfiles.ENGINE)
class JpaDisclosureStore(private val disclosures: KrDisclosureRepository) : DisclosureStorePort {
    @Transactional(readOnly = true)
    override fun known(receiptNos: Collection<String>): Set<String> =
        // SQLite 의 바인드 변수 한도를 넘지 않게 나눠 물음
        receiptNos.chunked(IN_CHUNK).flatMap { disclosures.findKnown(it) }.toSet()

    @Transactional
    override fun save(disclosure: KrDisclosure) {
        if (!disclosures.existsById(disclosure.entry.receiptNo))
            disclosures.save(toEntity(disclosure))
    }

    @Transactional(readOnly = true)
    override fun latestReceivedOn(): LocalDate? = disclosures.findLatestDay()?.let(LocalDate::parse)

    @Transactional(readOnly = true)
    override fun ofCorp(corpCode: String): List<KrDisclosure> =
        disclosures.findByCorp(corpCode).map(::toDomain)

    @Transactional(readOnly = true)
    override fun ofStock(stockCode: String, limit: Int): List<KrDisclosure> =
        disclosures.findByStock(stockCode, Limit.of(limit)).map(::toDomain)

    @Transactional(readOnly = true)
    override fun correctionsOf(receiptNos: Collection<String>): List<KrDisclosure> =
        receiptNos.chunked(IN_CHUNK).flatMap { disclosures.findCorrections(it) }.map(::toDomain)

    @Transactional(readOnly = true)
    override fun unclassified(): List<KrDisclosure> = disclosures.findUnclassified().map(::toDomain)

    @Transactional
    override fun recategorize(receiptNos: Collection<String>, category: DisclosureCategory) {
        receiptNos.chunked(IN_CHUNK).forEach { disclosures.recategorize(it, category.name) }
    }

    @Transactional(readOnly = true)
    override fun awaitingBody(query: BodyBacklogQuery): List<KrDisclosure> =
        disclosures
            .findAwaitingBody(
                query.categories.map { it.name },
                DisclosureBodyRule.MAX_ATTEMPTS,
                query.retryBefore,
                Limit.of(query.limit),
            )
            .map(::toDomain)

    @Transactional
    override fun recordBody(receiptNo: String, status: BodyStatus, at: Instant) {
        disclosures.recordBody(receiptNo, status.name, at)
    }

    private fun toEntity(disclosure: KrDisclosure) =
        KrDisclosureEntity(
            receiptNo = disclosure.entry.receiptNo,
            corpCode = disclosure.entry.corpCode,
            corpName = disclosure.entry.corpName,
            stockCode = disclosure.entry.symbol?.code,
            reportName = disclosure.entry.reportName,
            filerName = disclosure.entry.filerName,
            receivedOn = disclosure.entry.receivedOn.toString(),
            remark = disclosure.entry.remark,
            category = disclosure.category.name,
            supersedes = disclosure.supersedes,
            firstSeenAt = disclosure.firstSeenAt,
            documentId =
                disclosure.entry.symbol?.let {
                    KrDisclosure.documentIdOf(disclosure.entry.receiptNo).value
                },
        )

    private fun toDomain(row: KrDisclosureEntity) =
        KrDisclosure(
            entry =
                KrDisclosureEntry(
                    receiptNo = row.receiptNo,
                    corpCode = row.corpCode,
                    corpName = row.corpName,
                    symbol = row.stockCode?.let { Symbol(Market.KR, it) },
                    reportName = row.reportName,
                    filerName = row.filerName,
                    receivedOn = LocalDate.parse(row.receivedOn),
                    remark = row.remark,
                ),
            category = DisclosureCategory.valueOf(row.category),
            firstSeenAt = row.firstSeenAt,
            supersedes = row.supersedes,
        )

    companion object {
        private const val IN_CHUNK = 500
    }
}
