package com.suzukiscope.probe

import com.suzukiscope.core.ecu.KnownModule
import com.suzukiscope.core.ecu.KnownModules
import java.io.File

/** Short name of a module, e.g. "BCM" from "Body control module (BCM)", or its CAN id in hex. */
val KnownModule.short: String
    get() = Regex("\\(([^)]+)\\)").find(name)?.groupValues?.get(1) ?: "%03X".format(canId)

data class Options(
    val command: String,
    val host: String = "127.0.0.1",
    val port: Int = 35000,
    val modules: List<KnownModule> = emptyList(),
    val tables: List<Int>? = null,
    val seconds: Int = 120,
    val out: File = File("probe-out"),
    val filter: String? = null,
    /** injtest: cylinders to try, session sub-function to request first (null = none), retry interval. */
    val cylinders: List<Int> = listOf(1),
    val session: String? = null,
    val everySeconds: Int? = null,
    /** sessions: first sub-function to try, e.g. F2 to resume after a session the module couldn't leave. */
    val fromSession: Int = 0x01,
    /** balance: how many times each cylinder is cut (the order rotates each round). */
    val rounds: Int = 4,
    /** outputs: step name words to run (vvt, ocv, advance); null = all. */
    val only: List<String>? = null,
) {
    companion object {
        private val COMMANDS = setOf("discover", "ident", "sweep", "watch", "abc", "locktest", "enginetest", "services", "keytest", "enginescan", "injtest", "sessions", "listen", "check", "ioreport", "balance", "pedals", "cutrev", "outputs", "memcheck", "speed", "help")

        fun parse(args: List<String>): Options {
            val command = args.firstOrNull() ?: return Options("help")
            if (command in setOf("-h", "--help")) return Options("help")
            require(command in COMMANDS) { "unknown command '$command'" }
            var options = Options(command)
            var i = 1
            fun value(name: String): String = args.getOrNull(++i) ?: throw IllegalArgumentException("$name needs a value")
            while (i < args.size) {
                when (val arg = args[i]) {
                    "--host" -> options = options.copy(host = value(arg))
                    "--port" -> options = options.copy(port = number(arg, value(arg), 1..65535))
                    "--modules", "--module" -> options = options.copy(modules = parseModules(value(arg)))
                    "--tables" -> options = options.copy(tables = parseTables(value(arg)))
                    "--seconds" -> options = options.copy(seconds = number(arg, value(arg), 1..86_400))
                    "--out" -> options = options.copy(out = File(value(arg)))
                    "--only" -> options = options.copy(only = value(arg).split(",").map { it.trim() }.filter { it.isNotEmpty() })
                    "--filter" -> options = options.copy(filter = value(arg).also {
                        require(Regex("[0-7][0-9A-Fa-f]{2}/[0-7][0-9A-Fa-f]{2}").matches(it)) { "--filter must be ID/MASK in hex, e.g. 300/700" }
                    })
                    "--cyl", "--cylinders" -> options = options.copy(cylinders = value(arg).split(',').map { c ->
                        c.trim().toIntOrNull()?.takeIf { it in INJECTOR_MASKS } ?: throw IllegalArgumentException("--cyl takes cylinders 1-4, e.g. 1 or 1,2,3,4")
                    }.distinct())
                    "--session" -> options = options.copy(session = value(arg).uppercase().let { v ->
                        if (v == "NONE") null else v.removePrefix("0X").also {
                            val sub = it.toIntOrNull(16)
                            require(it.length == 2 && sub != null) { "--session takes a hex sub-function (e.g. 03, 92) or none" }
                            require(sub !in SKIPPED_SESSIONS) { "--session $it is a programming session; not allowed" }
                        }
                    })
                    "--rounds" -> options = options.copy(rounds = number(arg, value(arg), 1..10))
                    "--from" -> options = options.copy(fromSession = value(arg).toIntOrNull(16)?.takeIf { it in 0x01..0xFF }
                        ?: throw IllegalArgumentException("--from takes a hex session, e.g. F2"))
                    "--every" -> options = options.copy(everySeconds = number(arg, value(arg), 5..3_600))
                    else -> throw IllegalArgumentException("unknown option '$arg'")
                }
                i++
            }
            if (options.modules.isEmpty() && command == "discover") {
                options = options.copy(modules = CATALOGUE_CAN_IDS.map { KnownModule("%03X".format(it), it) })
            }
            if (options.modules.isEmpty() && command == "sessions") {
                options = options.copy(modules = parseModules("IPC"))
            }
            if (options.modules.isEmpty()) {
                require(command == "discover" || command == "sweep" || command == "ident" || command == "locktest" || command == "enginetest" || command == "services" || command == "keytest" || command == "enginescan" || command == "injtest" || command == "listen" || command == "check" || command == "ioreport" || command == "balance" || command == "pedals" || command == "cutrev" || command == "outputs" || command == "memcheck" || command == "speed" || command == "help") { "$command needs --modules, e.g. --modules BCM" }
                options = options.copy(modules = KnownModules.ALL)
            }
            return options
        }

        private fun number(name: String, text: String, range: IntRange): Int =
            text.toIntOrNull()?.takeIf { it in range } ?: throw IllegalArgumentException("$name must be a number in $range")

        /** "BCM,IPC", "271,274", "all"; unknown hex ids are allowed so other CAN modules can be tried. */
        fun parseModules(text: String): List<KnownModule> = text.split(',').map { it.trim() }.filter { it.isNotEmpty() }.flatMap { token ->
            if (token.equals("all", ignoreCase = true)) return@flatMap KnownModules.ALL
            KnownModules.ALL.firstOrNull { it.short.equals(token, ignoreCase = true) }?.let { return@flatMap listOf(it) }
            val id = token.removePrefix("0x").toIntOrNull(16)?.takeIf { it in 0..0x7FF }
                ?: throw IllegalArgumentException("unknown module '$token' (use ${KnownModules.ALL.joinToString(" ") { it.short }}, a hex CAN id, or all)")
            listOf(KnownModules.ALL.firstOrNull { it.canId == id } ?: KnownModule("CAN module %03X".format(id), id))
        }.distinctBy { it.canId }

        /** "00,08,D1-D3" -> [0x00, 0x08, 0xD1, 0xD2, 0xD3]. */
        fun parseTables(text: String): List<Int> = text.split(',').map { it.trim() }.filter { it.isNotEmpty() }.flatMap { token ->
            val parts = token.split('-').map { it.trim().toIntOrNull(16)?.takeIf { id -> id in 0..0xFF } ?: throw IllegalArgumentException("bad table id '$token' (hex 00-FF)") }
            when (parts.size) {
                1 -> parts
                2 -> (parts[0]..parts[1]).toList().also { require(it.isNotEmpty()) { "empty table range '$token'" } }
                else -> throw IllegalArgumentException("bad table range '$token'")
            }
        }.distinct()
    }
}

/** The last sweep's answering tables per module, so watch/abc can default to them. */
object TableLists {
    private fun file(outRoot: File, module: Int) = File(outRoot, "tables-%03X.txt".format(module))

    fun save(outRoot: File, module: Int, tables: List<Int>) {
        outRoot.mkdirs()
        file(outRoot, module).writeText(tables.joinToString(" ") { "%02X".format(it) } + "\n")
    }

    fun load(outRoot: File, module: Int): List<Int>? =
        file(outRoot, module).takeIf { it.exists() }?.readText()?.trim()?.split(Regex("\\s+"))
            ?.mapNotNull { it.toIntOrNull(16) }?.takeIf { it.isNotEmpty() }

    /** --tables is limited to what the module answered in the sweep: each unanswered table costs a 1.5 s timeout per pass. */
    fun resolve(options: Options, module: KnownModule): List<Int> {
        val swept = load(options.out, module.canId)
        val wanted = options.tables ?: swept
            ?: throw IllegalArgumentException("no table list for ${module.short}: run 'probe sweep --modules ${module.short}' first, or pass --tables")
        val usable = if (swept == null) wanted else wanted.filter { it in swept }
        require(usable.isNotEmpty()) { "${module.short} answered none of the requested tables in the last sweep" }
        return usable
    }
}
