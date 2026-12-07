package it.pieper.moneylog.settings

import it.pieper.loglib.settings.SecretCipher as SharedCipher
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Component
import org.springframework.web.server.ResponseStatusException

/**
 * Encrypts the keys and passwords the settings keep in the database, with `moneylog.secrets.key`
 * from config/moneylog.yml, in LogLib's format. The key lives outside the database, so a copy of the
 * database, e.g. a dump or a backup, gives none of them away.
 *
 * Without the key the settings keep no key or password. One that cannot be read, as the key
 * changed, counts as not set, so the administrator enters it again.
 */
@Component
class SecretCipher(@Value("\${moneylog.secrets.key:}") configuredKey: String) {
    private val cipher = try {
        SharedCipher(configuredKey) { field -> log.warn("The stored {} cannot be read with moneylog.secrets.key; enter it again in the settings", field) }
    } catch (invalid: IllegalStateException) {
        throw IllegalStateException("moneylog.secrets.key must be 32 random bytes in Base64, e.g. from: openssl rand -base64 32", invalid)
    }

    /**
     * The [secret] as the database keeps it. The [field] it belongs to is sealed in, so a value
     * copied into another field of the database does not open there.
     */
    fun seal(field: String, secret: String): String {
        if (secret.isNotEmpty() && !cipher.configured) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Keeping a key or password needs moneylog.secrets.key in config/moneylog.yml.")
        }
        return cipher.seal(field, secret)
    }

    /** The secret behind what [seal] made of it; empty for what this installation's key does not open. */
    fun open(field: String, sealed: String): String = cipher.open(field, sealed)

    private companion object {
        val log = LoggerFactory.getLogger(SecretCipher::class.java)
    }
}
