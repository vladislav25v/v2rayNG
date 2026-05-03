package com.v2ray.ang.diagnostics

import com.v2ray.ang.AppConfig
import com.v2ray.ang.handler.SettingsManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Credentials
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URI
import java.security.cert.CertificateException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLException
import javax.net.ssl.SSLSocket

class DiagnosticsResourceChecker {
    suspend fun checkTargets(
        targets: List<DiagnosticsTarget>,
        stage: String,
        useProxy: Boolean
    ): List<DiagnosticsTestResult> = buildList {
        for (target in targets) {
            add(checkTarget(target, stage, useProxy))
        }
    }

    private suspend fun checkTarget(
        target: DiagnosticsTarget,
        stage: String,
        useProxy: Boolean
    ): DiagnosticsTestResult = withContext(Dispatchers.IO) {
        val startedAt = System.currentTimeMillis()
        val completed = withTimeoutOrNull(18_000L) {
            if (useProxy) {
                return@withTimeoutOrNull checkTargetViaProxy(target, stage, startedAt)
            }

            val host = URI(target.url).host.orEmpty()
            val addresses = resolveAddresses(host)
            if (addresses.isNullOrEmpty()) {
                return@withTimeoutOrNull buildResult(
                    target = target,
                    stage = stage,
                    success = false,
                    dnsResolved = false,
                    tcpConnected = false,
                    tlsSucceeded = false,
                    latencyMs = null,
                    durationMs = System.currentTimeMillis() - startedAt,
                    httpStatus = null,
                    errorCode = DiagnosticsErrorCode.DNS_FAILURE,
                    errorStage = "dns"
                )
            }
            val ipAddress = addresses.first().hostAddress.orEmpty()

            val tcpOutcome = connectTcp(ipAddress, 443)
            if (!tcpOutcome.connected) {
                return@withTimeoutOrNull buildResult(
                    target = target,
                    stage = stage,
                    success = false,
                    dnsResolved = true,
                    tcpConnected = false,
                    tlsSucceeded = false,
                    latencyMs = null,
                    durationMs = System.currentTimeMillis() - startedAt,
                    httpStatus = null,
                    errorCode = tcpOutcome.errorCode,
                    errorStage = "tcp"
                )
            }

            val tlsOutcome = performTlsHandshake(host, ipAddress)
            if (!tlsOutcome.connected) {
                return@withTimeoutOrNull buildResult(
                    target = target,
                    stage = stage,
                    success = false,
                    dnsResolved = true,
                    tcpConnected = true,
                    tlsSucceeded = false,
                    latencyMs = null,
                    durationMs = System.currentTimeMillis() - startedAt,
                    httpStatus = null,
                    errorCode = tlsOutcome.errorCode,
                    errorStage = "tls"
                )
            }

            val httpOutcome = performHttpProbe(target, useProxy)
            buildResult(
                target = target,
                stage = stage,
                success = httpOutcome.success,
                dnsResolved = true,
                tcpConnected = true,
                tlsSucceeded = true,
                latencyMs = httpOutcome.latencyMs,
                durationMs = System.currentTimeMillis() - startedAt,
                httpStatus = httpOutcome.httpStatus,
                errorCode = httpOutcome.errorCode,
                errorStage = httpOutcome.errorStage
            )
        }

        completed ?: buildResult(
            target = target,
            stage = stage,
            success = false,
            dnsResolved = false,
            tcpConnected = false,
            tlsSucceeded = false,
            latencyMs = null,
            durationMs = System.currentTimeMillis() - startedAt,
            httpStatus = null,
            errorCode = DiagnosticsErrorCode.TIMEOUT,
            errorStage = "target"
        )
    }

    private suspend fun checkTargetViaProxy(
        target: DiagnosticsTarget,
        stage: String,
        startedAt: Long
    ): DiagnosticsTestResult {
        val proxyPort = SettingsManager.getHttpPort()
        if (proxyPort <= 0) {
            return buildResult(
                target = target,
                stage = stage,
                success = false,
                dnsResolved = false,
                tcpConnected = false,
                tlsSucceeded = false,
                latencyMs = null,
                durationMs = System.currentTimeMillis() - startedAt,
                httpStatus = null,
                errorCode = DiagnosticsErrorCode.LOCAL_PROXY_DISABLED,
                errorStage = "proxy"
            )
        }

        val proxyOutcome = connectTcp(AppConfig.LOOPBACK, proxyPort)
        if (!proxyOutcome.connected) {
            return buildResult(
                target = target,
                stage = stage,
                success = false,
                dnsResolved = false,
                tcpConnected = false,
                tlsSucceeded = false,
                latencyMs = null,
                durationMs = System.currentTimeMillis() - startedAt,
                httpStatus = null,
                errorCode = proxyOutcome.errorCode,
                errorStage = "proxy"
            )
        }

        val httpOutcome = performHttpProbe(target, useProxy = true)
        return buildResult(
            target = target,
            stage = stage,
            success = httpOutcome.success,
            dnsResolved = httpOutcome.success,
            tcpConnected = true,
            tlsSucceeded = httpOutcome.success,
            latencyMs = httpOutcome.latencyMs,
            durationMs = System.currentTimeMillis() - startedAt,
            httpStatus = httpOutcome.httpStatus,
            errorCode = httpOutcome.errorCode,
            errorStage = httpOutcome.errorStage
        )
    }

    private fun resolveAddresses(host: String): List<InetAddress>? {
        val executor = Executors.newSingleThreadExecutor()
        return try {
            val future = executor.submit<List<InetAddress>> {
                InetAddress.getAllByName(host).toList()
            }
            future.get(3, TimeUnit.SECONDS)
        } catch (_: TimeoutException) {
            null
        } catch (_: Exception) {
            null
        } finally {
            executor.shutdownNow()
        }
    }

    private suspend fun connectTcp(host: String, port: Int): SocketOutcome = withContext(Dispatchers.IO) {
        val socket = Socket()
        return@withContext try {
            val completed = withTimeoutOrNull(5_000L) {
                socket.connect(InetSocketAddress(host, port), 5_000)
                true
            } == true
            if (!completed) {
                SocketOutcome(false, DiagnosticsErrorCode.TIMEOUT)
            } else {
                SocketOutcome(true, null)
            }
        } catch (_: SocketTimeoutException) {
            SocketOutcome(false, DiagnosticsErrorCode.TIMEOUT)
        } catch (_: Exception) {
            SocketOutcome(false, DiagnosticsErrorCode.TCP_CONNECT_FAILURE)
        } finally {
            runCatching { socket.close() }
        }
    }

    private suspend fun performTlsHandshake(host: String, ipAddress: String): SocketOutcome = withContext(Dispatchers.IO) {
        val sslContext = SSLContext.getInstance("TLS")
        sslContext.init(null, null, null)
        val rawSocket = Socket()
        return@withContext try {
            val completed = withTimeoutOrNull(5_000L) {
                rawSocket.connect(InetSocketAddress(ipAddress, 443), 5_000)
                rawSocket.soTimeout = 5_000
                val sslSocket = sslContext.socketFactory.createSocket(rawSocket, host, 443, true) as SSLSocket
                sslSocket.use {
                    it.soTimeout = 5_000
                    it.startHandshake()
                }
                true
            } == true
            if (!completed) {
                SocketOutcome(false, DiagnosticsErrorCode.TIMEOUT)
            } else {
                SocketOutcome(true, null)
            }
        } catch (_: SocketTimeoutException) {
            SocketOutcome(false, DiagnosticsErrorCode.TIMEOUT)
        } catch (_: CertificateException) {
            SocketOutcome(false, DiagnosticsErrorCode.TLS_FAILURE)
        } catch (_: SSLException) {
            SocketOutcome(false, DiagnosticsErrorCode.TLS_FAILURE)
        } catch (_: Exception) {
            SocketOutcome(false, DiagnosticsErrorCode.TLS_FAILURE)
        } finally {
            runCatching { rawSocket.close() }
        }
    }

    private suspend fun performHttpProbe(
        target: DiagnosticsTarget,
        useProxy: Boolean
    ): HttpOutcome = withContext(Dispatchers.IO) {
        val startedAt = System.currentTimeMillis()
        val clientBuilder = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .writeTimeout(5, TimeUnit.SECONDS)
            .callTimeout(5, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)

        if (useProxy) {
            clientBuilder.proxy(
                Proxy(Proxy.Type.HTTP, InetSocketAddress(AppConfig.LOOPBACK, SettingsManager.getHttpPort()))
            )
            val proxyUsername = SettingsManager.getSocksUsername()
            val proxyPassword = SettingsManager.getSocksPassword()
            if (!proxyUsername.isNullOrBlank() && !proxyPassword.isNullOrBlank()) {
                clientBuilder.proxyAuthenticator { _, response ->
                    if (response.request.header("Proxy-Authorization") != null) {
                        null
                    } else {
                        response.request.newBuilder()
                            .header("Proxy-Authorization", Credentials.basic(proxyUsername, proxyPassword))
                            .build()
                    }
                }
            }
        }

        val request = Request.Builder()
            .url(target.url)
            .get()
            .header("User-Agent", "v2rayNG-diagnostics")
            .header("Connection", "close")
            .build()

        return@withContext try {
            clientBuilder.build().newCall(request).execute().use { response ->
                val duration = System.currentTimeMillis() - startedAt
                val success = response.code in target.acceptedHttpStatusCodes ||
                    (target.treatRedirectAsSuccess && response.code in 300..399)
                if (success) {
                    HttpOutcome(true, response.code, duration, null, null)
                } else {
                    HttpOutcome(false, response.code, duration, classifyHttpStatus(response.code), "http")
                }
            }
        } catch (_: SocketTimeoutException) {
            HttpOutcome(false, null, System.currentTimeMillis() - startedAt, DiagnosticsErrorCode.TIMEOUT, "http")
        } catch (_: Exception) {
            HttpOutcome(false, null, System.currentTimeMillis() - startedAt, DiagnosticsErrorCode.HTTP_FAILURE, "http")
        }
    }

    private fun classifyHttpStatus(statusCode: Int): DiagnosticsErrorCode {
        return when (statusCode) {
            403, 451 -> DiagnosticsErrorCode.RESOURCE_BLOCKED
            429 -> DiagnosticsErrorCode.HTTP_RATE_LIMIT
            else -> DiagnosticsErrorCode.HTTP_FAILURE
        }
    }

    private fun buildResult(
        target: DiagnosticsTarget,
        stage: String,
        success: Boolean,
        dnsResolved: Boolean,
        tcpConnected: Boolean,
        tlsSucceeded: Boolean,
        latencyMs: Long?,
        durationMs: Long?,
        httpStatus: Int?,
        errorCode: DiagnosticsErrorCode?,
        errorStage: String?
    ): DiagnosticsTestResult {
        return DiagnosticsTestResult(
            id = target.id,
            resource = target.resource,
            stage = stage,
            target = target.url,
            success = success,
            dnsResolved = dnsResolved,
            tcpConnected = tcpConnected,
            tlsSucceeded = tlsSucceeded,
            latencyMs = latencyMs,
            durationMs = durationMs,
            httpStatus = httpStatus,
            errorCode = errorCode?.name,
            errorStage = errorStage
        )
    }

    private data class SocketOutcome(
        val connected: Boolean,
        val errorCode: DiagnosticsErrorCode?
    )

    private data class HttpOutcome(
        val success: Boolean,
        val httpStatus: Int?,
        val latencyMs: Long?,
        val errorCode: DiagnosticsErrorCode?,
        val errorStage: String?
    )
}
