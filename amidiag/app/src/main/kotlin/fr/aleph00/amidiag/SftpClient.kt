package fr.aleph00.amidiag

import com.jcraft.jsch.*
import java.io.*
import java.net.ConnectException
import java.net.InetSocketAddress
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.security.GeneralSecurityException
import java.net.Socket
import java.security.KeyPair
import java.security.Signature
import java.security.interfaces.RSAPublicKey
import java.util.Base64

internal data class ArchiveConfig(
    val ssid: String, val ip: String, val port: Int, val user: String,
    val directory: String, val device: String, val fingerprint: String, val rsaHost: Boolean
) {
    init {
        require(ssid.isNotBlank() && ssid != "<unknown ssid>") { "Indiquer le nom exact du Wi-Fi." }
        require(privateIp(ip)) { "Indiquer une adresse IPv4 privée." }
        require(port in 1..65535 && user.isNotBlank()) { "Vérifier le compte et le port SSH." }
        require(directory.startsWith('/') && directory.split('/').drop(1).all {
            it.matches(Regex("[A-Za-z0-9._ -]+")) && it != "." && it != ".."
        }) { "Indiquer un dossier absolu existant, par exemple /archives/ami." }
        require(device.matches(Regex("[a-zA-Z0-9_-]{1,48}"))) { "Nom du téléphone invalide." }
        require(fingerprint.matches(Regex("SHA256:[A-Za-z0-9+/]{43}"))) { "Empreinte SSH SHA256 attendue." }
    }

    val destination get() = sha256().digest(listOf(ip, port, user, directory, device, fingerprint)
        .joinToString("\u0000").toByteArray()).hex()
}

internal fun fingerprint(blob: ByteArray) =
    "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(sha256().digest(blob))

private fun sshFields(vararg fields: ByteArray): ByteArray {
    val out = ByteArrayOutputStream()
    val data = DataOutputStream(out)
    fields.forEach { data.writeInt(it.size); data.write(it) }
    return out.toByteArray()
}

/** JSch delegates signing to the platform. Only the public key leaves Android Keystore. */
internal class PhoneIdentity(private val keys: KeyPair) : Identity {
    override fun getAlgName() = "ssh-rsa"
    override fun getName() = "AmiDiag"
    override fun isEncrypted() = false
    override fun clear() = Unit
    override fun setPassphrase(passphrase: ByteArray?) = false
    override fun getPublicKeyBlob(): ByteArray {
        val key = keys.public as RSAPublicKey
        return sshFields(algName.toByteArray(), key.publicExponent.toByteArray(), key.modulus.toByteArray())
    }
    fun authorizedKey() = "ssh-rsa " + Base64.getEncoder().encodeToString(publicKeyBlob) + " AmiDiag"
    override fun getSignature(data: ByteArray) = getSignature(data, "rsa-sha2-256")
    override fun getSignature(data: ByteArray, algorithm: String): ByteArray {
        val signer = Signature.getInstance(when (algorithm) {
            "rsa-sha2-256" -> "SHA256withRSA"
            "rsa-sha2-512" -> "SHA512withRSA"
            else -> error("Signature SSH non autorisée")
        })
        signer.initSign(keys.private)
        signer.update(data)
        return sshFields(algorithm.toByteArray(), signer.sign())
    }
}

internal class HostMismatch : IOException()

// Only fixed messages reach preferences and the dashboard. SSH errors can include server data.
internal class SshFailure(val problem: SshProblem, cause: Exception) : IOException(problem.label, cause)

internal enum class SshProblem(val label: String, val retry: Boolean = false) {
    TCP("Connexion TCP refusée · vérifier l’adresse et le port SSH", true),
    ROUTE("Serveur inaccessible depuis le Wi-Fi autorisé", true),
    TIMEOUT("Délai de connexion SSH dépassé · vérifier le réseau et le port", true),
    HOST_TYPE("Type de clé d’hôte incompatible · vérifier le choix ECDSA ou RSA"),
    NEGOTIATION("Négociation SSH impossible · vérifier les algorithmes acceptés par le serveur"),
    AUTH("Authentification SSH refusée · vérifier le compte et la clé du téléphone dans authorized_keys"),
    NO_KEY_AUTH("Le serveur ne propose pas l’authentification par clé publique pour ce compte"),
    SIGN("Signature SSH impossible · vérifier la clé du téléphone"),
    CHANNEL("Connexion SSH réussie · ouverture du sous-système SFTP impossible", true),
    CLOSED("Connexion interrompue par le serveur SSH", true),
    HANDSHAKE("Échec du dialogue SSH avant authentification · vérifier le port et le journal SSH", true),
    LOGIN("Clé d’hôte vérifiée · échec pendant l’authentification SSH", true);

    companion object {
        fun classify(e: Exception, pinned: Boolean, authenticated: Boolean): SshProblem {
            val causes = generateSequence<Throwable>(e) { it.cause }.take(8).toList()
            val message = e.message.orEmpty()
            return when {
                authenticated -> CHANNEL
                causes.any { it is SocketTimeoutException } -> TIMEOUT
                causes.any { it is NoRouteToHostException } -> ROUTE
                causes.any { it is ConnectException } -> TCP
                e is JSchAlgoNegoFailException && e.algorithmName == "server_host_key" -> HOST_TYPE
                e is JSchAlgoNegoFailException -> NEGOTIATION
                e is JSchSessionDisconnectException -> CLOSED
                pinned && causes.any { it is GeneralSecurityException } -> SIGN
                message.startsWith("Auth fail for methods '") && "publickey" !in message -> NO_KEY_AUTH
                message.startsWith("Auth fail") -> AUTH
                pinned -> LOGIN
                else -> HANDSHAKE
            }
        }
    }
}

private class PinnedHost(val pin: String) : HostKeyRepository {
    var checked = false
    var mismatch = false
    override fun check(host: String, key: ByteArray): Int {
        checked = true
        mismatch = fingerprint(key) != pin
        return if (mismatch) HostKeyRepository.CHANGED else HostKeyRepository.OK
    }
    override fun add(key: HostKey?, ui: UserInfo?) = error("Fixed host key")
    override fun remove(host: String?, type: String?) = error("Fixed host key")
    override fun remove(host: String?, type: String?, key: ByteArray?) = error("Fixed host key")
    override fun getKnownHostsRepositoryID() = "AmiDiag"
    override fun getHostKey() = emptyArray<HostKey>()
    override fun getHostKey(host: String?, type: String?) = emptyArray<HostKey>()
}

internal fun withSftp(
    config: ArchiveConfig, key: PhoneIdentity, socket: () -> Socket,
    allowed: () -> Boolean, work: (ArchiveRemote) -> Unit
) {
    val host = PinnedHost(config.fingerprint)
    val client = JSch().apply {
        hostKeyRepository = host
        addIdentity(key, null)
    }
    val session = client.getSession(config.user, config.ip, config.port)
    session.setConfig("StrictHostKeyChecking", "yes")
    session.setConfig("PreferredAuthentications", "publickey")
    session.setConfig("PubkeyAcceptedAlgorithms", "rsa-sha2-512,rsa-sha2-256")
    session.setConfig("server_host_key", if (config.rsaHost) "rsa-sha2-512,rsa-sha2-256" else "ecdsa-sha2-nistp256")
    session.setConfig("kex", "ecdh-sha2-nistp256,ecdh-sha2-nistp384")
    session.setSocketFactory(object : com.jcraft.jsch.SocketFactory {
        override fun createSocket(host: String, port: Int): Socket {
            check(allowed())
            val s = socket()
            try {
                s.connect(InetSocketAddress(host, port), 8000)
                return s
            } catch (e: Exception) { s.close(); throw e }
        }
        override fun getInputStream(s: Socket) = s.getInputStream()
        override fun getOutputStream(s: Socket) = s.getOutputStream()
    })
    var authenticated = false
    try {
        session.timeout = 15000
        session.connect(10000)
        authenticated = true
        check(allowed())
        val channel = session.openChannel("sftp") as ChannelSftp
        channel.connect(10000)
        val remote = OpenSftp(channel, allowed)
        remote.enter(config)
        work(remote)
    } catch (e: JSchException) {
        if (host.mismatch) throw HostMismatch()
        throw SshFailure(SshProblem.classify(e, host.checked, authenticated), e)
    } finally {
        session.disconnect()
    }
}

private class OpenSftp(val channel: ChannelSftp, val allowed: () -> Boolean) : ArchiveRemote {
    private fun stat(file: String): SftpATTRS? {
        check(allowed())
        return try { channel.lstat(file) } catch (e: SftpException) {
            if (e.id != ChannelSftp.SSH_FX_NO_SUCH_FILE) throw e
            null
        }
    }

    fun enter(config: ArchiveConfig) {
        check(allowed())
        channel.cd(config.directory)
        if (channel.getExtension("hardlink@openssh.com") != "1") throw UnsupportedOperationException()
        if (stat(config.device) == null) channel.mkdir(config.device)
        check(stat(config.device)?.isDir == true)
        channel.cd(config.device)
    }

    override fun size(name: String): Long? = stat(name)?.let {
        if (!it.isReg) throw ArchiveConflict(name)
        it.size
    }
    override fun read(name: String): InputStream = channel.get(name)
    override fun append(name: String): OutputStream = channel.put(name, ChannelSftp.APPEND)
    override fun link(existing: String, new: String) = channel.hardlink(channel.pwd() + "/" + existing, channel.pwd() + "/" + new)
    override fun removeTemporary(name: String) {
        check(allowed() && name.endsWith(".tar.part"))
        channel.rm(name)
    }
}
