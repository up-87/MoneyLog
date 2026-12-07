package it.pieper.moneylog.auth.persistence

import it.pieper.moneylog.Gender
import it.pieper.moneylog.jooq.tables.records.UsersRecord
import it.pieper.moneylog.jooq.tables.references.ACTIVITY_LOG
import it.pieper.moneylog.jooq.tables.references.USERS
import org.jooq.Condition
import org.jooq.DSLContext
import org.jooq.impl.DSL
import org.springframework.stereotype.Repository
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID

@Repository
class UserRepository(private val dsl: DSLContext) {
    fun findById(id: UUID): User? = findWhere(USERS.ID.eq(id))

    fun existsById(id: UUID): Boolean = dsl.fetchExists(USERS, USERS.ID.eq(id))

    fun findByUsernameIgnoreCase(username: String): User? = findWhere(sameUsername(username))

    fun findByEmailIgnoreCase(email: String): User? = findWhere(sameEmail(email))

    fun existsByUsernameIgnoreCase(username: String): Boolean = dsl.fetchExists(USERS, sameUsername(username))

    fun existsByEmailIgnoreCase(email: String): Boolean = dsl.fetchExists(USERS, sameEmail(email))

    /** The number of accounts besides the built-in administrator. */
    fun count(): Int = dsl.fetchCount(USERS, USERS.ROLE.ne(Role.ADMIN))

    /** A new account, unconfirmed until its owner confirms the email address. */
    fun create(
        username: String,
        email: String,
        passwordHash: String,
        birthDate: LocalDate?,
        gender: Gender = Gender.UNSPECIFIED,
        id: UUID = UUID.randomUUID(),
    ): User {
        val now = now()
        return dsl.insertInto(USERS)
            .set(USERS.ID, id)
            .set(USERS.USERNAME, username)
            .set(USERS.EMAIL, email)
            .set(USERS.PASSWORD_HASH, passwordHash)
            .set(USERS.BIRTH_DATE, birthDate)
            .set(USERS.GENDER, gender)
            .set(USERS.SESSION_VERSION, 0)
            .set(USERS.CREATED_AT, now)
            .set(USERS.UPDATED_AT, now)
            .returning()
            .fetchSingle()
            .toUser()
    }

    /** The owner signed in with username or address and password just now. */
    fun markLoggedIn(id: UUID) {
        dsl.update(USERS).set(USERS.LAST_LOGIN_AT, now()).where(USERS.ID.eq(id)).execute()
    }

    fun updateLanguage(id: UUID, language: String) {
        dsl.update(USERS).set(USERS.LANGUAGE, language).where(USERS.ID.eq(id), USERS.LANGUAGE.ne(language)).execute()
    }

    fun markEmailVerified(id: UUID) {
        dsl.update(USERS).set(USERS.EMAIL_VERIFIED_AT, now()).set(USERS.UPDATED_AT, now()).where(USERS.ID.eq(id)).execute()
    }

    fun updateProfile(id: UUID, birthDate: LocalDate?, gender: Gender, country: String? = null) {
        dsl.update(USERS)
            .set(USERS.BIRTH_DATE, birthDate)
            .set(USERS.GENDER, gender)
            .set(USERS.COUNTRY, country)
            .set(USERS.UPDATED_AT, now())
            .where(USERS.ID.eq(id))
            .execute()
    }

    fun updateUsername(id: UUID, username: String) {
        dsl.update(USERS).set(USERS.USERNAME, username).set(USERS.UPDATED_AT, now()).where(USERS.ID.eq(id)).execute()
    }

    /** A confirmed new address; it counts as confirmed from now on. */
    fun updateEmail(id: UUID, email: String) {
        dsl.update(USERS)
            .set(USERS.EMAIL, email)
            .set(USERS.EMAIL_VERIFIED_AT, now())
            .set(USERS.UPDATED_AT, now())
            .where(USERS.ID.eq(id))
            .execute()
    }

    /**
     * Sets the built-in administrator's first password and its email address, confirmed only when
     * [emailVerified]; null when MoneyLog was already set up, so only the first of two racing
     * visitors succeeds.
     */
    fun setUpAdmin(passwordHash: String, email: String, emailVerified: Boolean): User? =
        dsl.update(USERS)
            .set(USERS.PASSWORD_HASH, passwordHash)
            .set(USERS.EMAIL, email)
            .set(USERS.EMAIL_VERIFIED_AT, if (emailVerified) now() else null)
            .set(USERS.UPDATED_AT, now())
            .where(USERS.ROLE.eq(Role.ADMIN), USERS.PASSWORD_HASH.isNull)
            .returning()
            .fetchOne()
            ?.toUser()

    /** Whether the built-in administrator still waits for its first password. */
    fun adminWithoutPassword(): Boolean = dsl.fetchExists(USERS, USERS.ROLE.eq(Role.ADMIN).and(USERS.PASSWORD_HASH.isNull))

    /** The built-in administrator, created with the schema; it is never deleted and never changes. */
    fun adminId(): UUID = dsl.select(USERS.ID).from(USERS).where(USERS.ROLE.eq(Role.ADMIN)).fetchSingle(USERS.ID)!!

    fun updatePasswordHash(id: UUID, passwordHash: String) {
        dsl.update(USERS).set(USERS.PASSWORD_HASH, passwordHash).set(USERS.UPDATED_AT, now()).where(USERS.ID.eq(id)).execute()
    }

    /** Invalidates every access token issued so far; returns the new session version. */
    fun incrementSessionVersion(id: UUID): Int =
        dsl.update(USERS)
            .set(USERS.SESSION_VERSION, USERS.SESSION_VERSION.plus(1))
            .where(USERS.ID.eq(id))
            .returning(USERS.SESSION_VERSION)
            .fetchSingle(USERS.SESSION_VERSION)!!

    /** Every account with when it was created and last signed in, by name. */
    fun allListed(): List<ListedUser> =
        dsl.selectFrom(USERS).orderBy(DSL.lower(USERS.USERNAME)).fetch { ListedUser(it.toUser(), it.createdAt!!, it.lastLoginAt) }

    fun updateRole(id: UUID, role: Role) {
        dsl.update(USERS).set(USERS.ROLE, role).set(USERS.UPDATED_AT, now()).where(USERS.ID.eq(id)).execute()
    }

    /** Deletes the account; the database removes everything that belongs to it, and the log forgets its name. */
    fun delete(id: UUID) {
        dsl.update(ACTIVITY_LOG).setNull(ACTIVITY_LOG.ACTOR_NAME).where(ACTIVITY_LOG.ACTOR_ID.eq(id)).execute()
        dsl.update(ACTIVITY_LOG).setNull(ACTIVITY_LOG.TARGET_LABEL)
            .where(ACTIVITY_LOG.TARGET_TYPE.eq("USER"), ACTIVITY_LOG.TARGET_ID.eq(id))
            .execute()
        dsl.deleteFrom(USERS).where(USERS.ID.eq(id)).execute()
    }

    /** Removes every account but the built-in administrator. */
    fun deleteAll() {
        dsl.deleteFrom(USERS).where(USERS.ROLE.ne(Role.ADMIN)).execute()
    }

    private fun findWhere(condition: Condition): User? = dsl.selectFrom(USERS).where(condition).fetchOne()?.toUser()

    private fun sameUsername(username: String) = DSL.lower(USERS.USERNAME).eq(username.lowercase())

    private fun sameEmail(email: String) = DSL.lower(USERS.EMAIL).eq(email.lowercase())

    private fun now() = OffsetDateTime.now(ZoneOffset.UTC)

    private fun UsersRecord.toUser() = User(id, username, email, passwordHash, birthDate, gender!!, sessionVersion!!, emailVerifiedAt != null, role!!, language!!, country)
}

/** An account in the list of accounts: when it was created and when it last signed in with its password, if ever. */
data class ListedUser(val user: User, val createdAt: OffsetDateTime, val lastLoginAt: OffsetDateTime?)
