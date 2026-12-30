package tv.own.owntv.features.nasbackup

import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2CreateOptions
import com.hierynomus.mssmb2.SMB2Dialect
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.security.bc.BCSecurityProvider
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.share.DiskShare
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import tv.own.owntv.core.download.DownloadServer
import tv.own.owntv.core.download.DownloadServerProfile
import tv.own.owntv.core.download.DownloadServerProfileStore
import tv.own.owntv.core.network.StreamHeaders

/**
 * Writes, fetches and deletes one file on a saved server. Core reads and lists these servers but keeps its own
 * upload to itself, so this does the same with the same rules: a hidden partial file renamed into place,
 * never over an existing one, no redirects, and SMB only when signed, or encrypted for `smb3://`.
 */
class NasUpload(http: OkHttpClient, private val server: DownloadServer, private val servers: DownloadServerProfileStore) {
    private val client = http.newBuilder().followRedirects(false).followSslRedirects(false)
        .callTimeout(10, TimeUnit.MINUTES).writeTimeout(2, TimeUnit.MINUTES).build()

    suspend fun put(profile: DownloadServerProfile, folders: List<String>, name: String, file: File) {
        val partial = ".owntv-${UUID.randomUUID()}.part"
        if (profile.smb) {
            val password = servers.password(profile)
            runInterruptible(Dispatchers.IO) {
                smb(profile, password) { share, path ->
                    try {
                        share.openFile(
                            path(folders + partial), setOf(AccessMask.GENERIC_WRITE, AccessMask.FILE_READ_ATTRIBUTES, AccessMask.DELETE),
                            null, emptySet(), SMB2CreateDisposition.FILE_CREATE, setOf(SMB2CreateOptions.FILE_NON_DIRECTORY_FILE),
                        ).use { remote ->
                            remote.outputStream.use { out -> file.inputStream().use { it.copyTo(out, SMB_CHUNK) } }
                            remote.rename(path(folders + name), false)
                        }
                    } catch (e: Exception) {
                        runCatching { share.rm(path(folders + partial)) }
                        throw e
                    }
                }
            }
            return
        }
        val auth = authorization(profile)
        val from = url(profile, folders + partial)
        try {
            call(from, auth, "PUT", file.asRequestBody("application/octet-stream".toMediaType()))
            call(from, auth, "MOVE", headers = mapOf("Destination" to url(profile, folders + name).toString(), "Overwrite" to "F"))
        } catch (e: IOException) {
            runCatching { call(from, auth, "DELETE") }
            throw e
        }
    }

    /** Streams a file of the server into [to]; false when [goOn] said to stop. Core only reads small files, whole. */
    suspend fun get(profile: DownloadServerProfile, folders: List<String>, name: String, to: File, goOn: () -> Boolean): Boolean {
        fun copy(from: InputStream): Boolean {
            val buffer = ByteArray(SMB_CHUNK)
            to.outputStream().use { out ->
                while (true) {
                    if (!goOn()) return false
                    val n = from.read(buffer)
                    if (n < 0) return true
                    out.write(buffer, 0, n)
                }
            }
        }
        var whole = false
        if (profile.smb) {
            val password = servers.password(profile)
            runInterruptible(Dispatchers.IO) {
                smb(profile, password) { share, path ->
                    share.openFile(path(folders + name), setOf(AccessMask.GENERIC_READ), null, setOf(SMB2ShareAccess.FILE_SHARE_READ), SMB2CreateDisposition.FILE_OPEN, setOf(SMB2CreateOptions.FILE_NON_DIRECTORY_FILE))
                        .use { remote -> whole = remote.inputStream.use(::copy) }
                }
            }
        } else {
            val request = Request.Builder().url(url(profile, folders + name))
            authorization(profile).forEach { (k, v) -> request.header(k, v) }
            runInterruptible(Dispatchers.IO) {
                client.newCall(request.build()).execute().use {
                    if (!it.isSuccessful) throw IOException("HTTP ${it.code}")
                    whole = copy(it.body.byteStream())
                }
            }
        }
        return whole
    }

    suspend fun delete(profile: DownloadServerProfile, folders: List<String>, name: String) {
        if (profile.smb) {
            val password = servers.password(profile)
            runInterruptible(Dispatchers.IO) { smb(profile, password) { share, path -> share.rm(path(folders + name)) } }
        } else {
            call(url(profile, folders + name), authorization(profile), "DELETE")
        }
    }

    private suspend fun authorization(profile: DownloadServerProfile): Map<String, String> = StreamHeaders.decode(server.readHeaders(profile))

    private fun url(profile: DownloadServerProfile, parts: List<String>): HttpUrl {
        val root = profile.root.toHttpUrl()
        return root.newBuilder().encodedPath(root.encodedPath.trimEnd('/').ifEmpty { "/" }).apply { parts.forEach(::addPathSegment) }.build()
    }

    private suspend fun call(url: HttpUrl, auth: Map<String, String>, method: String, body: RequestBody? = null, headers: Map<String, String> = emptyMap()) =
        runInterruptible(Dispatchers.IO) {
            val request = Request.Builder().url(url).method(method, body)
            (auth + headers).forEach { (k, v) -> request.header(k, v) }
            client.newCall(request.build()).execute().use { if (!it.isSuccessful) throw IOException("HTTP ${it.code}") }
        }

    /** [block] gets the share and a function turning folder names into a path on it. */
    private fun smb(profile: DownloadServerProfile, password: String?, block: (DiskShare, (List<String>) -> String) -> Unit) {
        val address = smbAddress(profile.root)
        val config = SmbConfig.builder().withSecurityProvider(BCSecurityProvider())
            .withSigningRequired(true).withEncryptData(address.encrypted).withDfsEnabled(false)
            .withTimeout(20, TimeUnit.SECONDS).withSoTimeout(30, TimeUnit.SECONDS)
        if (address.encrypted) config.withDialects(SMB2Dialect.SMB_3_1_1, SMB2Dialect.SMB_3_0_2, SMB2Dialect.SMB_3_0)
        SMBClient(config.build()).use { smb ->
            smb.connect(address.host).use { connection ->
                val user = profile.username
                val session = connection.authenticate(
                    AuthenticationContext(user.substringAfter('\\'), password.orEmpty().toCharArray(), user.substringBefore('\\', "")),
                )
                session.use {
                    val encrypted = it.shouldEncryptData() && connection.negotiatedProtocol.dialect.isSmb3x
                    if (!encrypted && (address.encrypted || !it.isSigningRequired)) throw IOException("SMB protection refused")
                    (it.connectShare(address.share) as DiskShare).use { share -> block(share) { parts -> (address.base + parts).joinToString("\\") } }
                }
            }
        }
    }

    private companion object {
        const val SMB_CHUNK = 256 * 1024
    }
}

internal data class SmbAddress(val host: String, val share: String, val base: List<String>, val encrypted: Boolean)

/** `smb://host/share/folder`, already checked by core when the server was saved. */
internal fun smbAddress(root: String): SmbAddress {
    val url = ("https://" + root.substringAfter("://")).toHttpUrl()
    val parts = url.pathSegments.filter { it.isNotEmpty() }
    require(parts.isNotEmpty())
    return SmbAddress(url.host, parts.first(), parts.drop(1), root.startsWith("smb3://", ignoreCase = true))
}
