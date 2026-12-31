package com.syzygyhub.core.logging

import com.syzygyhub.core.ManualClock
import com.syzygyhub.foundation.contracts.logging.LogEntry
import com.syzygyhub.foundation.contracts.logging.LogLevel
import com.syzygyhub.foundation.contracts.logging.LoggerProtocol
import com.syzygyhub.foundation.primitives.time.SyzygyTimestamp
import kotlin.test.Test
import kotlin.test.assertEquals

class LoggerClockTest {
    private val times = mutableListOf<Long>()
    private val destination =
        object : LogDestination {
            override fun write(
                level: LogLevel,
                message: String,
                metadata: Map<String, String>,
                timestamp: SyzygyTimestamp,
                error: Throwable?,
            ) {
                times += timestamp.millisecondsSinceEpoch
            }
        }

    @Test
    fun `entries are stamped by the given clock, also through the protocol shortcuts`() {
        val logger = Logger(ManualClock(1_234))
        logger.addDestination(destination)
        val protocol: LoggerProtocol = logger

        logger.log(LogLevel.INFO, "a")
        protocol.debug("b")
        protocol.info("c")
        protocol.warning("d")
        protocol.error("e")
        protocol.critical("f")

        assertEquals(List(6) { 1_234L }, times)
    }

    @Test
    fun `an entry keeps its own timestamp`() {
        val logger = Logger(ManualClock(1_234))
        logger.addDestination(destination)

        logger.log(LogEntry(LogLevel.INFO, "a", SyzygyTimestamp(7)))

        assertEquals(listOf(7L), times)
    }
}
