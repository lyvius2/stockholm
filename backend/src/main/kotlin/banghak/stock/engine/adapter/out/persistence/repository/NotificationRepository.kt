package banghak.stock.engine.adapter.out.persistence.repository

import banghak.stock.engine.adapter.out.persistence.entity.NotificationEntity
import java.time.Instant
import org.springframework.data.domain.Limit
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param

interface NotificationRepository : JpaRepository<NotificationEntity, String> {
    @Query(
        "select count(n) from NotificationEntity n " +
            "where n.userId = :userId and n.kind = :kind and n.dedupeKey = :dedupeKey"
    )
    fun countSame(
        @Param("userId") userId: String,
        @Param("kind") kind: String,
        @Param("dedupeKey") dedupeKey: String,
    ): Long

    @Query(
        "select n from NotificationEntity n where n.userId = :userId " +
            "order by n.createdAt desc, n.notificationId desc"
    )
    fun findRecent(@Param("userId") userId: String, limit: Limit): List<NotificationEntity>

    @Query(
        "select count(n) from NotificationEntity n where n.userId = :userId and n.readAt is null"
    )
    fun countUnread(@Param("userId") userId: String): Long

    @Modifying
    @Query(
        "update NotificationEntity n set n.readAt = :at " +
            "where n.userId = :userId and n.readAt is null and n.notificationId in :ids"
    )
    fun markRead(
        @Param("userId") userId: String,
        @Param("ids") ids: Collection<String>,
        @Param("at") at: Instant,
    ): Int

    @Modifying
    @Query(
        "update NotificationEntity n set n.readAt = :at " +
            "where n.userId = :userId and n.readAt is null"
    )
    fun markAllRead(@Param("userId") userId: String, @Param("at") at: Instant): Int

    @Modifying
    @Query("delete from NotificationEntity n where n.userId = :userId and n.createdAt < :before")
    fun deleteOld(@Param("userId") userId: String, @Param("before") before: Instant): Int
}
