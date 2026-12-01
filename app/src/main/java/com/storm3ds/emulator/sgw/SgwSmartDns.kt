package com.storm3ds.emulator.sgw

import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Protocol
import java.net.Inet4Address
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

object SgwSmartDns : Dns {
    private val SGW_HOSTS = listOf("stormgamesworld.ru", "storm-games.world")
    private const val SGW_FALLBACK_IP = "87.255.6.63"
    private const val DNS_TIMEOUT_SECONDS = 4L
    private const val DNS_CACHE_TTL_MS = 5 * 60_000L

    private data class CachedDnsEntry(
        val addresses: List<InetAddress>,
        val expiresAtMs: Long,
    )

    private val dnsCache = ConcurrentHashMap<String, CachedDnsEntry>()

    private val dnsExecutor: ExecutorService = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "SgwDnsLookup").apply { isDaemon = true }
    }

    override fun lookup(hostname: String): List<InetAddress> {
        val cacheKey = hostname.trim().lowercase(Locale.ROOT)
        val now = System.currentTimeMillis()
        dnsCache[cacheKey]?.let { cached ->
            if (cached.expiresAtMs > now && cached.addresses.isNotEmpty()) {
                return cached.addresses
            }
        }

        val future = dnsExecutor.submit<List<InetAddress>> {
            Dns.SYSTEM.lookup(hostname)
        }
        return try {
            val system = future.get(DNS_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            val resolved = if (isSgwHost(hostname)) {
                val nonLocal = system.filterNot { it.isLoopbackAddress || it.isAnyLocalAddress }
                val fallbackIp = runCatching { InetAddress.getByName(SGW_FALLBACK_IP) }.getOrNull()
                if (fallbackIp == null) {
                    nonLocal
                } else if (nonLocal.any { it.hostAddress == SGW_FALLBACK_IP || it == fallbackIp }) {
                    nonLocal
                } else {
                    nonLocal + fallbackIp
                }
            } else {
                system
            }
            val ordered = preferIpv4(resolved).ifEmpty { fallbackForHost(hostname) }
            dnsCache[cacheKey] = CachedDnsEntry(ordered, System.currentTimeMillis() + DNS_CACHE_TTL_MS)
            ordered
        } catch (e: InterruptedException) {
            future.cancel(true)
            Thread.currentThread().interrupt()
            fallbackForHost(hostname)
        } catch (e: ExecutionException) {
            val cause = e.cause
            if (cause is InterruptedException) {
                Thread.currentThread().interrupt()
            }
            fallbackForHost(hostname)
        } catch (_: Throwable) {
            future.cancel(true)
            fallbackForHost(hostname)
        }
    }

    private fun preferIpv4(addresses: List<InetAddress>): List<InetAddress> {
        if (addresses.size <= 1) return addresses
        return addresses.sortedBy { if (it is Inet4Address) 0 else 1 }
    }

    private fun isSgwHost(hostname: String): Boolean {
        return SGW_HOSTS.any { host ->
            hostname.equals(host, ignoreCase = true) ||
                hostname.endsWith(".$host", ignoreCase = true)
        }
    }

    private fun fallbackForHost(hostname: String): List<InetAddress> {
        if (isSgwHost(hostname)) {
            return listOf(InetAddress.getByName(SGW_FALLBACK_IP))
        }
        throw UnknownHostException("Unable to resolve host: $hostname")
    }

    fun createFastHttpClient(
        connectTimeoutSec: Long = 10L,
        readTimeoutSec: Long = 30L,
        writeTimeoutSec: Long = 30L,
        callTimeoutSec: Long = 0L,
        maxRequestsPerHost: Int = 16,
    ): OkHttpClient {
        val dispatcher = Dispatcher().apply {
            maxRequests = 64
            this.maxRequestsPerHost = maxRequestsPerHost
        }
        return OkHttpClient.Builder()
            .dns(this)
            .dispatcher(dispatcher)
            .connectionPool(ConnectionPool(16, 5, TimeUnit.MINUTES))
            .protocols(listOf(Protocol.HTTP_2, Protocol.HTTP_1_1))
            .retryOnConnectionFailure(true)
            .connectTimeout(connectTimeoutSec, TimeUnit.SECONDS)
            .readTimeout(readTimeoutSec, TimeUnit.SECONDS)
            .writeTimeout(writeTimeoutSec, TimeUnit.SECONDS)
            .apply {
                if (callTimeoutSec > 0L) {
                    callTimeout(callTimeoutSec, TimeUnit.SECONDS)
                }
            }
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    fun createHttpClient(readTimeoutSeconds: Long = 60L): OkHttpClient {
        return createFastHttpClient(
            connectTimeoutSec = 15L,
            readTimeoutSec = readTimeoutSeconds,
            writeTimeoutSec = 30L,
            callTimeoutSec = 0L,
            maxRequestsPerHost = 16,
        )
    }
}
