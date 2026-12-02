package banghak.stock.engine

import banghak.stock.core.port.NewsPort
import banghak.stock.engine.adapter.out.keychain.KeychainProperties
import banghak.stock.shared.config.StockholmProperties
import banghak.stock.support.EngineDatabaseTest
import java.nio.file.Path
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired

/** 테스트 컨텍스트가 사용자의 실제 앱 데이터와 실제 외부 피드를 건드리지 않음. */
class TestIsolationTest : EngineDatabaseTest() {
    @Autowired private lateinit var properties: StockholmProperties
    @Autowired private lateinit var newsSources: List<NewsPort>
    @Autowired private lateinit var keychain: KeychainProperties

    @Test
    @DisplayName("데이터 폴더는 실제 앱 데이터 폴더가 아니고, 뉴스 피드는 비어 있으며, Keychain은 제품 계정을 가리키지 않음")
    fun usesNeitherRealDataNorRealFeeds() {
        val realDataDir =
            Path.of(System.getProperty("user.home"), "Library", "Application Support", "Stockholm")

        assertThat(properties.dataDir.toAbsolutePath().startsWith(realDataDir)).isFalse()
        assertThat(newsSources.flatMap { it.feeds }).isEmpty()
        assertThat(keychain.account).isNotEqualTo(KeychainProperties().account)
    }
}
