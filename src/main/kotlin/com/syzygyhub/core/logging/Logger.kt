package com.syzygyhub.core.logging

import com.syzygyhub.foundation.contracts.logging.LogEntry
import com.syzygyhub.foundation.contracts.logging.LogLevel
import com.syzygyhub.foundation.contracts.logging.LoggerProtocol
import com.syzygyhub.foundation.primitives.time.SystemTimeProvider
import com.syzygyhub.foundation.primitives.time.SyzygyTimestamp
import com.syzygyhub.foundation.primitives.time.TimeProvider
import java.util.concurrent.CopyOnWriteArrayList

/**
 * A destination that receives formatted log messages with metadata.
 */
interface LogDestination {
    /**
     * Writes a log [message] at the given [level] with [metadata], the [timestamp] of the
     * entry, and an optional [error].
     */
    fun write(
        level: LogLevel,
        message: String,
        metadata: Map<String, String>,
        timestamp: SyzygyTimestamp,
        error: Throwable? = null,
    )
}

/**
 * Console log destination that prints to stdout in a human-readable format.
 */
class ConsoleLogDestination : LogDestination {
    override fun write(
        level: LogLevel,
        message: String,
        metadata: Map<String, String>,
        timestamp: SyzygyTimestamp,
        error: Throwable?,
    ) {
        val meta = if (metadata.isEmpty()) "" else " $metadata"
        println("[${level.name}] @${timestamp.millisecondsSinceEpoch} $message$meta")
        if (error != null) {
            println("[${level.name}] Exception: ${error.message}")
            error.printStackTrace(System.out)
        }
    }
}

/**
 * Logger that routes messages through registered [LogDestination] instances,
 * each gated by a minimum log level.
 *
 * Implements [LoggerProtocol] from Foundation so that Core's logger can be
 * supplied wherever a Foundation-typed logger is expected.  Because [LogLevel]
 * is now Foundation's type directly, no level translation is required when
 * receiving entries via [LoggerProtocol.log].
 *
 * @param timeProvider the clock that stamps entries made without a timestamp.
 */
class Logger(private val timeProvider: TimeProvider = SystemTimeProvider()) : LoggerProtocol {
    private data class DestinationEntry(
        val destination: LogDestination,
        val minLevel: LogLevel,
    )

    private val destinations = CopyOnWriteArrayList<DestinationEntry>()

    /**
     * Adds a [destination] that will receive messages at or above [minLevel].
     * Defaults to [LogLevel.DEBUG], the most permissive Foundation level.
     */
    fun addDestination(
        destination: LogDestination,
        minLevel: LogLevel = LogLevel.DEBUG,
    ) {
        destinations.add(DestinationEntry(destination, minLevel))
    }

    /**
     * Logs a [message] at the given [level] with optional [metadata] and [error]. The
     * entry is forwarded to all destinations whose minimum level is met. The [timestamp]
     * is read from the logger's clock unless you pass one.
     */
    fun log(
        level: LogLevel,
        message: String,
        metadata: Map<String, String> = emptyMap(),
        timestamp: SyzygyTimestamp = timeProvider.now(),
        error: Throwable? = null,
    ) {
        for (entry in destinations) {
            if (level >= entry.minLevel) {
                entry.destination.write(level, message, metadata, timestamp, error)
            }
        }
    }

    // The LoggerProtocol shortcuts stamp entries with system time; these use the logger's clock.

    override fun debug(
        message: String,
        metadata: Map<String, String>,
    ) = log(LogLevel.DEBUG, message, metadata)

    override fun info(
        message: String,
        metadata: Map<String, String>,
    ) = log(LogLevel.INFO, message, metadata)

    override fun warning(
        message: String,
        metadata: Map<String, String>,
    ) = log(LogLevel.WARNING, message, metadata)

    override fun error(
        message: String,
        error: Throwable?,
        metadata: Map<String, String>,
    ) = log(LogLevel.ERROR, message, metadata, error = error)

    override fun critical(
        message: String,
        error: Throwable?,
        metadata: Map<String, String>,
    ) = log(LogLevel.CRITICAL, message, metadata, error = error)

    // -------------------------------------------------------------------------
    // LoggerProtocol implementation
    // -------------------------------------------------------------------------

    /**
     * Satisfies [LoggerProtocol.log] by forwarding the entry directly.
     * [LogLevel] is Foundation's type so no mapping is required.
     */
    override fun log(entry: LogEntry) {
        log(entry.level, entry.message, entry.metadata, entry.timestamp, entry.error)
    }
}
