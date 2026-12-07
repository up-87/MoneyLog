package it.pieper.moneylog.config

import com.nimbusds.jose.jwk.RSAKey
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.nio.file.FileSystems
import java.nio.file.attribute.PosixFilePermission
import java.nio.file.attribute.PosixFilePermissions
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPrivateKey
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import java.util.Properties
import java.util.UUID

@Configuration
class JwtKeyStore {
    @Bean
    fun rsaKey(@Value("\${moneylog.jwt.key-path:./data/jwt-keypair.properties}") keyPath: Path): RSAKey {
        val absolutePath = keyPath.toAbsolutePath().normalize()
        Files.createDirectories(requireNotNull(absolutePath.parent))

        return FileChannel.open(
            absolutePath.resolveSibling("${absolutePath.fileName}.lock"),
            StandardOpenOption.CREATE,
            StandardOpenOption.WRITE,
        ).use { channel ->
            channel.lock().use {
                if (Files.exists(absolutePath)) load(absolutePath) else generateAndSave(absolutePath)
            }
        }
    }

    private fun load(path: Path): RSAKey {
        // A key copied or restored into place may be readable by others; it is nobody else's.
        if (posix) runCatching { Files.setPosixFilePermissions(path, OWNER_ONLY) }
        val properties = Properties().apply { Files.newInputStream(path).use(::load) }
        val decoder = Base64.getDecoder()
        val keyFactory = KeyFactory.getInstance("RSA")
        val publicKey = keyFactory.generatePublic(
            X509EncodedKeySpec(decoder.decode(properties.getProperty("publicKey")))
        ) as RSAPublicKey
        val privateKey = keyFactory.generatePrivate(
            PKCS8EncodedKeySpec(decoder.decode(properties.getProperty("privateKey")))
        ) as RSAPrivateKey
        return RSAKey.Builder(publicKey)
            .privateKey(privateKey)
            .keyID(properties.getProperty("keyId"))
            .build()
    }

    private fun generateAndSave(path: Path): RSAKey {
        val keyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val keyId = UUID.randomUUID().toString()
        val encoder = Base64.getEncoder()
        val properties = Properties().apply {
            setProperty("keyId", keyId)
            setProperty("publicKey", encoder.encodeToString(keyPair.public.encoded))
            setProperty("privateKey", encoder.encodeToString(keyPair.private.encoded))
        }
        // Its owner's alone from the moment it exists, where the file system knows owners: created
        // first and narrowed afterwards, anyone on the machine could open it in between.
        if (posix) Files.createFile(path, PosixFilePermissions.asFileAttribute(OWNER_ONLY)) else Files.createFile(path)
        Files.newOutputStream(path, StandardOpenOption.WRITE).use {
            properties.store(it, "MoneyLog JWT signing key - keep secret")
        }
        return RSAKey.Builder(keyPair.public as RSAPublicKey)
            .privateKey(keyPair.private as RSAPrivateKey)
            .keyID(keyId)
            .build()
    }

    private companion object {
        val OWNER_ONLY = setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE)
        val posix = "posix" in FileSystems.getDefault().supportedFileAttributeViews()
    }
}
