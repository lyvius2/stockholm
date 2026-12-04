package banghak.stock.engine.adapter.out.persistence.entity

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant

@Entity
@Table(name = "notification")
class NotificationEntity(
    @Id @Column(name = "notification_id") val notificationId: String,
    @Column(name = "user_id", nullable = false) val userId: String,
    @Column(nullable = false) val kind: String,
    @Column(name = "dedupe_key", nullable = false) val dedupeKey: String,
    @Column(nullable = false) val title: String,
    @Column val body: String?,
    @Column(name = "link_json") val linkJson: String?,
    @Column(name = "created_at", nullable = false) val createdAt: Instant,
    @Column(name = "read_at") val readAt: Instant? = null,
)
