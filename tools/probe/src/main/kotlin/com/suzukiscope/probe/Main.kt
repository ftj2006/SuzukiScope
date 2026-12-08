package com.suzukiscope.probe

import com.suzukiscope.core.elm327.Elm327Protocol
import com.suzukiscope.core.log.describeError
import com.suzukiscope.core.session.Elm327LiveDataSource
import com.suzukiscope.core.transport.WifiTransport
import java.io.File
import java.io.IOException
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.system.exitProcess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

const val USAGE = """SuzukiScope probe: discovery of CAN module tables and services from the laptop.
Table reads go through core's ReadOnlyServices (21, 22, 1A). Commands marked WRITES send output controls.

First start the Windows bridge (see tools/probe/README.md), then in WSL:

  probe check
      Run this first: confirms the bridge, the adapter and the car answer (adapter id, battery
      voltage, VIN). Exits non-zero if any of them is missing.

  probe discover [--modules 261,7E4,...]
      Read-only: which CAN ids answer (1A 87, else 21 00). Defaults to every CAN id in the field catalogue.
      Prints the --modules list to use for sweep and ident; a silent id would cost a sweep about 3.5 min.

  probe ident [--modules BCM,IPC,...]
      Read each module's identification (1A 80-9F).

  probe listen [--seconds 300] [--filter 300/700]
      Passive bus capture (ATMA, silent): logs every CAN frame the adapter sees to bus.log.
      Stops after --seconds or when probe-out/stop exists.

  probe locktest
      WRITES to the BCM: one all-door-lock output control (30 02 07 08 01 00 00), then release.

  probe enginetest
      WRITES to the engine ECU: SZ Viewer's MI lamp output (30 06 07 80 xx 00 00) on 3 s, off 3 s, then release.

  probe services [--modules BCM,IPC]
      Which diagnostic services each module accepts: bare service bytes, seed requests (no keys), non-programming sessions.

  probe keytest
      Sends up to 5 wrong security keys to the BCM (27 02 00 00), with seed requests between, to learn its lock-out rules.

  probe enginescan
      Discovers the engine ECU's output-control ids by sending only the release sub-function (30 <id> 00); actuates nothing.

  probe speed
      Read-only: times 21 00 reads from the ABS and engine in several ways (about a minute, ignition on) to find
      the quickest. Writes speed.txt.

  probe memcheck
      Read-only: does the engine ECU allow memory reads (service 23)? Sends a few one- or four-byte reads; no session
      change or security access. Prints a verdict and writes memcheck.txt.

  probe pedals [--seconds 120] [--modules BCM --tables 08]
      Read-only (one 21 table, default the engine ECU's 00): prints every byte that changes, to find the clutch,
      brake and handbrake switches while you press them. Bytes that change on their own in the first 6 s are ignored.

  probe cutrev [--cyl 1] [--seconds 20]
      Engine warm and idling. Holds one injector cut (re-sent each second) while you apply throttle; logs rpm/throttle to
      cutrev.csv and reports the highest throttle the ECU still accepted. Releases on q + Enter, time, movement or rpm > 3500.
  probe outputs [--only vvt,ocv,advance]
      Engine warm and idling. Commands VVT 4/10/16/24 deg, OCV on/off and fix ignition advance one at a time (5 s each),
      logging rpm, cam byte 48, its target-actual byte 49 and advance to outputs.csv. Always releases.
  probe balance [--cyl 1,2,3,4] [--rounds 4]
      WRITES to the engine ECU: cuts each injector in turn (about 1.2 s, always released) while reading rpm from 21 00,
      and reports the mean rpm dip per cylinder. The cut order rotates each round. Warm engine, idle, parked.

  probe ioreport
      Sends only 30 0B 01 and 30 0B 02 (report state / report conditions of the injector output) to the engine
      ECU; nothing is operated. Raw replies go to ioreport.txt.

  probe injtest [--cyl 1[,2,3,4]] [--session none|03|92|..] [--every 30 --seconds 1800]
      WRITES to the engine ECU: SZ Viewer's Disable Injector (30 0B 07 <mask> <mask> 00 00), held 1 s if accepted,
      always released. Reads 21 00 first and logs RPM, coolant, speed, brake/clutch etc. with each reply to
      injtest.csv; skips any attempt while the car is moving. --session requests 10 <xx> before each attempt.
      --every retries until accepted (e.g. from a cold start); q + Enter or probe-out/stop ends it.

  probe sessions [--modules IPC] [--from F2]
      Tries every diagnostic session 10 01-10 FF except programming (02, 85) and, in each accepted one, the bare
      write-type services (3B, 30, 2E, 31) and a seed request. Nothing is written. Defaults to the cluster (IPC).

  probe sweep [--modules BCM,IPC,...]
      Find which 21 xx tables each module answers, save the list, and dump each table once.
      Defaults to every known module (BCM IPC ABS PS CSW).

  probe watch --modules BCM[,IPC] [--tables 00,08,D1-D3] [--seconds 120]
      Read the tables continuously and log them to CSV. While it runs, type what you are doing
      (e.g. "left indicator on") and press Enter to mark it; q + Enter (or creating the file
      probe-out/stop) stops early.
      Prints which bytes changed, and which changed within 3 s of each mark.

  probe abc --modules BCM[,IPC] [--tables ...]
      Read A, read B with nothing changed, make one change, read C; reports stable bytes that changed.

Options:
  --host 127.0.0.1   --port 35000   adapter bridge address
  --out probe-out    output folder (each run gets a dated subfolder)
Modules: BCM IPC ABS PS CSW, a hex CAN id (e.g. 271), or all.
Tables default to the last sweep's list for that module (probe-out/tables-<id>.txt)."""

fun main(args: Array<String>) {
    val options = try {
        Options.parse(args.toList())
    } catch (e: IllegalArgumentException) {
        System.err.println("probe: ${e.message}\n")
        System.err.println(USAGE)
        exitProcess(2)
    }
    if (options.command == "help") {
        println(USAGE)
        return
    }
    val plan = try {
        if (options.command in setOf("discover", "sweep", "ident", "locktest", "enginetest", "services", "keytest", "enginescan", "injtest", "sessions", "listen", "check", "ioreport", "balance", "pedals", "cutrev", "outputs", "memcheck", "speed")) emptyList() else options.modules.map { it.canId to TableLists.resolve(options, it) }
    } catch (e: IllegalArgumentException) {
        System.err.println("probe: ${e.message}")
        exitProcess(2)
    }
    val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
    val runDir = File(options.out, "$stamp-${options.command}").apply { mkdirs() }
    if (options.command == "listen") {
        // Passive: no VIN read or other requests, only the adapter's own setup commands.
        val stopFile = File(options.out, "stop").apply { delete() }
        val code = runBlocking {
            try {
                listen(options.host, options.port, runDir, options.seconds * 1000L, { stopFile.exists() }, options.filter)
                0
            } catch (e: Exception) {
                System.err.println("probe: ${describeError(e)}. Is the Windows bridge running?")
                1
            }
        }
        stopFile.delete()
        println("Output: ${runDir.path}")
        exitProcess(code)
    }
    val source = Elm327LiveDataSource(WifiTransport(options.host, options.port), Elm327Protocol.CAN_11BIT_500K)

    val exitCode = runBlocking {
        try {
            println("Connecting to the adapter through ${options.host}:${options.port} ...")
            try {
                source.connect()
            } catch (e: IOException) {
                // With mirrored networking a closed port times out rather than refusing.
                throw IOException("cannot reach ${options.host}:${options.port} (${describeError(e)}). Is the Windows bridge running?", e)
            }
            println("Connected. VIN: ${source.vin ?: "not read (is the ignition on?)"}")
            val reader = LiveModuleReader(source)
            when (options.command) {
                "check" -> {
                    val adapter = source.client.sendCommand("ATI", 2000).replace("\r", " ").replace(">", "").trim()
                    val volts = source.client.sendCommand("ATRV", 2000).replace("\r", " ").replace(">", "").trim()
                    println("Adapter: $adapter")
                    println("Battery: $volts")
                    if (source.vin == null) {
                        println("Car: no VIN reply. Is the ignition on?")
                        throw IOException("the car did not answer")
                    }
                    println("Car: answering. Ready for the other commands.")
                }
                "locktest" -> lockTest(source, runDir)
                "enginetest" -> engineTest(source, runDir)
                "services" -> services(source, options.modules, runDir)
                "keytest" -> keyTest(source, runDir)
                "enginescan" -> engineScan(source, runDir)
                "memcheck" -> memCheck(source, runDir)
                "speed" -> speedTest(source, runDir)
                "injtest" -> {
                    val stop = stopSignal(options)
                    injTest(
                        source, runDir, options.cylinders, options.session,
                        everyMs = options.everySeconds?.let { it * 1000L },
                        limitMs = options.seconds * 1000L,
                        stop = stop,
                    )
                }
                "ioreport" -> ioReport(source, runDir)
                "pedals" -> pedals(
                    source, runDir, options.seconds,
                    canId = options.modules.singleOrNull()?.canId ?: 0x7E0,
                    table = options.tables?.firstOrNull() ?: 0x00,
                    stop = stopSignal(options),
                )
                "balance" -> balanceTest(source, runDir, options.cylinders.takeIf { it.size > 1 } ?: listOf(1, 2, 3, 4), options.rounds, stopSignal(options))
                "cutrev" -> cutRev(source, runDir, options.cylinders.first(), options.seconds.coerceAtMost(60), stop = stopSignal(options))
                "outputs" -> outputsTest(source, runDir, only = options.only, stop = stopSignal(options))
                "sessions" -> sessions(source, options.modules, runDir, from = options.fromSession)
                "ident" -> identify(source, options.modules, runDir)
                "discover" -> discover(source, options.modules.map { it.canId }, runDir)
                "sweep" -> Sweep(reader, options.out, runDir).run(options.modules)
                "watch" -> runWatch(reader, plan, options, runDir)
                "abc" -> Abc(reader, runDir, prompt = { text ->
                    println(text)
                    withContext(Dispatchers.IO) { readlnOrNull().orEmpty() }
                }).run(plan)
            }
            0
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            System.err.println("probe: ${describeError(e)}")
            1
        } finally {
            File(runDir, "io.log").writeText(source.ioLog.toText())
            runCatching { source.disconnect() }
            println("Output: ${runDir.path}")
        }
    }
    exitProcess(exitCode)
}

/** Stops on q + Enter typed in the terminal, or when <out>/stop exists. */
private fun stopSignal(options: Options): () -> Boolean {
    val typed = AtomicBoolean(false)
    Thread {
        while (true) {
            val line = readlnOrNull() ?: break
            if (line.trim().equals("q", ignoreCase = true)) { typed.set(true); break }
        }
    }.apply { isDaemon = true }.start()
    val stopFile = File(options.out, "stop").apply { delete() }
    return { typed.get() || stopFile.exists() }
}

private suspend fun runWatch(reader: ModuleReader, plan: List<Pair<Int, List<Int>>>, options: Options, runDir: File) {
    File(runDir, "watch.csv").bufferedWriter().use { csv ->
        val watch = Watch(reader, csv)
        val stop = AtomicBoolean(false)
        Thread {
            while (true) {
                val line = readlnOrNull() ?: break
                if (line.trim().equals("q", ignoreCase = true)) {
                    stop.set(true)
                    break
                }
                watch.mark(line.trim().ifEmpty { "mark" })
                println("  marked: ${line.trim().ifEmpty { "mark" }}")
            }
        }.apply { isDaemon = true }.start()
        println("Watching for ${options.seconds} s: " + plan.joinToString("; ") { (module, tables) -> "%03X %s".format(module, tables.joinToString(" ") { "21%02X".format(it) }) })
        println("Type what you are doing and press Enter to mark it; q + Enter stops.")
        // Lets a caller without a terminal stop the run: create <out>/stop.
        val stopFile = File(options.out, "stop").apply { delete() }
        val result = watch.run(plan, options.seconds * 1000L) { stop.get() || stopFile.exists() }
        stopFile.delete()
        val report = ByteActivity.toText(ByteActivity.analyse(result.samples, result.markers), result.startMs)
        File(runDir, "report.txt").writeText(report)
        println("${result.passes} passes.")
        println(report)
    }
}
