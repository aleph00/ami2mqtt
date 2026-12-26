package fr.aleph00.amidiag

import fr.aleph00.amidiag.capture.Trip
import com.jcraft.jsch.JSchException
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import java.io.*
import java.net.*
import java.nio.file.Files
import java.security.KeyPairGenerator
import java.util.Base64
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPOutputStream
import kotlin.test.*

class ArchiveTest {
    private val dir = Files.createTempDirectory(File("build").absoluteFile.toPath(), "ami-archive").toFile()
    private val folder = dir.resolve("ami-1797897600000-12345678-9abc-4def-b012-3456789abcde").apply { mkdir() }
    private val csv = folder.resolve("000000.csv.gz")
    private val raw = folder.resolve("000000.log.gz")
    private val remote = dir.resolve("remote").apply { mkdir() }
    private val local = object : ArchiveRemote {
        override fun size(name: String) = remote.resolve(name).takeIf { it.exists() }?.length()
        override fun read(name: String) = remote.resolve(name).inputStream()
        override fun append(name: String) = FileOutputStream(remote.resolve(name), true)
        override fun link(existing: String, new: String) {
            Files.createLink(remote.resolve(new).toPath(), remote.resolve(existing).toPath())
        }
        override fun removeTemporary(name: String) { check(remote.resolve(name).delete()) }
    }

    @BeforeTest fun segments() {
        for (f in listOf(csv, raw)) GZIPOutputStream(f.outputStream()).use {
            it.write(kotlin.random.Random(42).nextBytes(90000))
        }
    }
    @AfterTest fun clean() { dir.deleteRecursively() }

    private fun command(vararg args: String) {
        val p = ProcessBuilder(*args).directory(dir).redirectErrorStream(true).start()
        val message = p.inputStream.bufferedReader().readText()
        assertEquals(0, p.waitFor(), message)
    }

    @Test fun tarIsStableAndContainsOnlyOriginalSegmentsAndMetadata() {
        assumeTrue(File("/usr/bin/tar").canExecute() && File("/usr/bin/sha256sum").canExecute())
        val trip = Trip(folder.name, 16, 0.1, null, null, null, null, null, null, null, null, 0, 0)
        trip.saveSummary(dir, "58X")
        folder.resolve("extra.txt").writeText("ignored")
        val archive = TripArchive(folder)
        archive.transfer(local, "home", dir) { true }
        val tar = remote.resolve(archive.name)
        command("tar", "-xf", tar.path)
        command("sha256sum", "-c", "SHA256SUMS")
        assertFalse(dir.resolve("extra.txt").exists())
        assertContentEquals(csv.readBytes(), dir.resolve(csv.name).readBytes())
        assertContentEquals(raw.readBytes(), dir.resolve(raw.name).readBytes())
        assertEquals("closed", JSONObject(dir.resolve("bilan.json").readText()).getString("status"))
        val restarted = TripArchive(folder)
        assertTrue(restarted.verified("home"))
        assertFalse(restarted.verified("elsewhere"))
        restarted.transfer(local, "home", dir) { true }
        assertEquals(1, remote.list()!!.size)
        folder.resolve("000001.log.gz.part").writeText("partial")
        val incomplete = TripArchive(folder)
        assertFalse(incomplete.verified("home"))
        val interruptedTar = dir.resolve("interrupted.tar")
        incomplete.build(interruptedTar, { true })
        command("tar", "-xf", interruptedTar.path)
        assertEquals("partial", dir.resolve("000001.log.gz.part").readText())
        assertEquals("interrupted", JSONObject(dir.resolve("bilan.json").readText()).getString("status"))
    }

    @Test fun resumeOnlyOnIdenticalPrefixAndNeverReplaceFinal() {
        val archive = TripArchive(folder)
        val part = remote.resolve(archive.name + ".part")
        val final = remote.resolve(archive.name)
        assertFails { archive.transfer(local, "home", dir) { part.length() < 1000 } }
        assertTrue(part.length() > 0)
        assertFalse(archive.verified("home"))
        assertFalse(final.exists())
        val prefix = part.readBytes()
        part.writeText("other")
        assertFailsWith<ArchiveConflict> { archive.transfer(local, "home", dir) { true } }
        assertEquals("other", part.readText())
        part.writeBytes(prefix)
        TripArchive(folder).transfer(local, "home", dir) { true }
        assertFalse(part.exists())
        assertTrue(final.length() > prefix.size)
        final.writeText("existing")
        assertFailsWith<ArchiveConflict> { archive.transfer(local, "other", dir) { true } }
        assertEquals("existing", final.readText())
        assertFalse(archive.verified("other"))
        assertTrue(csv.exists() && raw.exists())
    }

    @Test fun noSpaceAndConcurrentUploadKeepSources() {
        val archive = TripArchive(folder)
        assertFailsWith<ArchiveSpace> { archive.build(dir.resolve("temp"), { true }, 512) }
        val race = object : ArchiveRemote by local {
            override fun link(existing: String, new: String) {
                remote.resolve(new).writeText("concurrent")
                local.link(existing, new)
            }
        }
        assertFailsWith<IOException> { archive.transfer(race, "home", dir) { true } }
        assertFalse(archive.verified("home"))
        assertEquals("concurrent", remote.resolve(archive.name).readText())
        assertTrue(csv.exists() && raw.exists())
    }

    @Test fun corruptedUploadNeverBecomesFinal() {
        val archive = TripArchive(folder)
        val bad = object : ArchiveRemote by local {
            override fun read(name: String) = ByteArrayInputStream(ByteArray(local.size(name)!!.toInt()))
        }
        assertFailsWith<ArchiveConflict> { archive.transfer(bad, "home", dir) { true } }
        assertFalse(remote.resolve(archive.name).exists())
        assertFalse(archive.verified("home"))
    }

    @Test fun connectionErrorsDoNotExposeServerDetails() {
        fun classify(e: Exception) = SshProblem.classify(e, false, false)
        assertEquals(SshProblem.TCP, classify(JSchException("private", ConnectException())))
        assertEquals(SshProblem.TIMEOUT, classify(JSchException("private", SocketTimeoutException())))
        assertEquals(SshProblem.ROUTE, classify(JSchException("private", NoRouteToHostException())))
        assertEquals(SshProblem.NO_KEY_AUTH, classify(JSchException("Auth fail for methods 'password'")))
        assertEquals(SshProblem.CHANNEL, SshProblem.classify(JSchException("private"), true, true))
        assertEquals(SshProblem.LOGIN, SshProblem.classify(JSchException("private"), true, false))
        assertEquals(SshProblem.HANDSHAKE, classify(JSchException("private")))
        assertFalse(SshProblem.AUTH.retry)
        assertTrue(SshProblem.TIMEOUT.retry)
    }

    @Test(timeout = 45000) fun isolatedOpenSsh() {
        val sshd = File("/usr/sbin/sshd")
        assumeTrue(sshd.canExecute() && File("/usr/bin/ssh-keygen").canExecute() && System.getProperty("user.name") != "root")
        val loopback = InetAddress.getByName("127.0.0.1")
        val port = ServerSocket(0, 1, loopback).use { it.localPort }
        val key = PhoneIdentity(KeyPairGenerator.getInstance("RSA").apply { initialize(3072) }.generateKeyPair())
        dir.resolve("authorized_keys").writeText("restrict " + key.authorizedKey() + "\n")
        command("ssh-keygen", "-q", "-t", "ecdsa", "-b", "256", "-N", "", "-f", "host")
        val blob = Base64.getDecoder().decode(dir.resolve("host.pub").readText().split(" ")[1])
        val config = ArchiveConfig("test", "192.168.10.1", port, checkNotNull(System.getProperty("user.name")),
            remote.path, "phone", fingerprint(blob), false)
        val conf = dir.resolve("sshd_config")
        conf.writeText("""
            ListenAddress 127.0.0.1
            Port $port
            HostKey $dir/host
            PidFile $dir/pid
            AuthorizedKeysFile $dir/authorized_keys
            AuthenticationMethods publickey
            AllowUsers ${config.user}
            UsePAM no
            DisableForwarding yes
            PermitTTY no
            ForceCommand internal-sftp
            Subsystem sftp internal-sftp
        """.trimIndent())
        val log = dir.resolve("sshd.log")
        val process = ProcessBuilder(sshd.path, "-D", "-e", "-f", conf.path)
            .redirectErrorStream(true).redirectOutput(log).start()
        try {
            val until = System.nanoTime() + 4_000_000_000
            while (runCatching { Socket(loopback, port).close() }.isFailure) {
                check(process.isAlive && System.nanoTime() < until)
                Thread.sleep(25)
            }
            fun socket() = object : Socket() {
                override fun connect(endpoint: SocketAddress, timeout: Int) =
                    super.connect(InetSocketAddress(loopback, port), timeout)
            }
            assertFailsWith<HostMismatch> {
                withSftp(config.copy(fingerprint = fingerprint(byteArrayOf(1))), key, ::socket, { true }) {
                    fail("Wrong host accepted")
                }
            }
            val incompatible = assertFailsWith<SshFailure> {
                withSftp(config.copy(rsaHost = true), key, ::socket, { true }) {
                    fail("Wrong host type accepted")
                }
            }
            assertEquals(SshProblem.HOST_TYPE, incompatible.problem)
            val authorized = dir.resolve("authorized_keys")
            val original = authorized.readText()
            authorized.writeText("")
            val refused = assertFailsWith<SshFailure> {
                withSftp(config, key, ::socket, { true }) { fail("Unexpected authentication") }
            }
            assertEquals(SshProblem.AUTH, refused.problem)
            authorized.writeText(original)
            val archive = TripArchive(folder)
            val phone = remote.resolve("phone")
            withSftp(config, key, ::socket, { true }) { server ->
                val part = phone.resolve(archive.name + ".part")
                assertFails { archive.transfer(server, config.destination, dir) { part.length() < 1000 } }
                assertTrue(part.length() > 0)
            }
            withSftp(config, key, ::socket, { true }) { server ->
                archive.transfer(server, config.destination, dir) { true }
                archive.transfer(server, config.destination, dir) { true }
                assertTrue(archive.verified(config.destination))
                assertEquals(listOf(archive.name), phone.list()!!.toList())
            }
        } catch (e: Throwable) {
            throw AssertionError(log.readText(), e)
        } finally {
            process.destroy()
            process.waitFor(3, TimeUnit.SECONDS)
        }
    }
}
