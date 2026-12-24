package auth.infrastructure.persistence.repository

import auth.common.enums.UserRestrictionType
import auth.infrastructure.persistence.entity.UserRestrictionEntity
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository
import java.util.Optional
import java.util.UUID

@Repository
interface UserRestrictionJpaRepository : JpaRepository<UserRestrictionEntity, UUID> {
    fun findAllByUserId(userId: UUID): List<UserRestrictionEntity>
    fun findAllByUserIdIn(userIds: Collection<UUID>): List<UserRestrictionEntity>
    fun findByUserIdAndType(userId: UUID, type: UserRestrictionType): Optional<UserRestrictionEntity>
    fun deleteByUserIdAndType(userId: UUID, type: UserRestrictionType)
}
