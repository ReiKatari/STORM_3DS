package com.storm3ds.emulator.sgw

import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Protocol
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

object SgwSmartDns : Dns {
    private val SGW_HOSTS = listOf("stormgamesworld.ru", "storm-games.world")
    private const val SGW_FALLBACK_IP = "87.255.6.63"
    private const val DNS_TIMEOUT_SECONDS = 4L

    private val dnsExecutor: ExecutorService = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "SgwDnsLookup").apply { isDaemon = true }
    }

    override fun lookup(hostname: String): List<InetAddress> {
        val future = dnsExecutor.submit<List<InetAddress>> {
            Dns.SYSTEM.lookup(hostname)
        }
        return try {
            val system = future.get(DNS_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            if (!isSgwHost(hostname)) {
                return system
            }
            val filtered = system.filterNot { it.isLoopbackAddress || it.isAnyLocalAddress }
            val fallback = runCatching { InetAddress.getByName(SGW_FALLBACK_IP) }.getOrNull()
            if (filtered.isEmpty()) {
                fallback?.let { listOf(it) } ?: fallbackForHost(hostname)
            } else if (fallback != null && filtered.none { it.hostAddress == fallback.hostAddress }) {
                filtered + fallback
            } else {
                filtered
            }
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

    fun createHttpClient(readTimeoutSeconds: Long = 60L): OkHttpClient {
        return OkHttpClient.Builder()
            .dns(this)
            .protocols(listOf(Protocol.HTTP_1_1))
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(readTimeoutSeconds, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }
}
