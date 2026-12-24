package auth.infrastructure.persistence.entity

import auth.common.enums.UserRestrictionType
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Id
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import java.time.Instant
import java.util.UUID

@Entity
@Table(
    name = "user_restrictions",
    schema = "auth",
    uniqueConstraints = [UniqueConstraint(name = "uq_user_restrictions_user_type", columnNames = ["user_id", "type"])],
)
class UserRestrictionEntity(
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    var id: UUID = UUID.randomUUID(),

    @Column(name = "user_id", nullable = false)
    var userId: UUID = UUID.randomUUID(),

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 16)
    var type: UserRestrictionType = UserRestrictionType.LOGIN,

    @Column(name = "reason", nullable = false, length = 500)
    var reason: String = "",

    @Column(name = "created_by")
    var createdBy: UUID? = null,

    @Column(name = "created_at", nullable = false)
    var createdAt: Instant = Instant.now(),

    @Column(name = "expires_at")
    var expiresAt: Instant? = null,
)
