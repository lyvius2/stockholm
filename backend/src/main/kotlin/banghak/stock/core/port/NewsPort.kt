package banghak.stock.core.port

import banghak.stock.core.domain.knowledge.NewsArticle
import banghak.stock.core.domain.knowledge.NewsFeed

/**
 * 뉴스 출처.
 * 구현체마다 자기가 받아 올 피드 목록을 가짐.
 */
interface NewsPort {
    val feeds: List<NewsFeed>

    /**
     * 피드의 최신 기사를 받음.
     * 발행 시각을 알 수 없는 기사는 빼고 돌려줌.
     *
     * @throws banghak.stock.core.domain.error.NewsUnavailableException 피드를 받지 못했거나 읽을 수 없으면 발생함
     */
    fun fetch(feed: NewsFeed): List<NewsArticle>
}
