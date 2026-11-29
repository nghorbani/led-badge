package io.github.nghorbani.ledbadge.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The nine display modes, as the header numbers them. */
object BankMode {
    const val SCROLL_LEFT = 0
    const val SCROLL_RIGHT = 1
    const val SCROLL_UP = 2
    const val SCROLL_DOWN = 3
    const val STILL = 4
    const val ANIMATION = 5
    const val DROP = 6
    const val CURTAIN = 7
    const val LASER = 8

    val ALL = 0..8
    val SCROLL = SCROLL_LEFT..SCROLL_DOWN

    /** Still, drop, curtain and laser show one message in one frame. */
    fun isSingleMessage(mode: Int) = mode == STILL || mode in DROP..LASER
}

/** One animation frame: 11 rows of 48 '#' (lit) or '.' (dark) characters. */
@Serializable
data class Frame(val rows: List<String>)

/**
 * One of the badge's eight banks. A bank keeps both its messages and its frames; only the list its
 * mode uses is drawn and sent, so switching the mode loses nothing.
 */
@Serializable
data class Bank(
    val mode: Int = BankMode.SCROLL_LEFT,
    val speed: Int = 4,
    val blink: Boolean = false,
    val border: Boolean = false,
    val messages: List<String> = emptyList(),
    val frames: List<Frame> = emptyList(),
)

/** What the app edits and the badge shows: eight banks and one brightness. */
@Serializable
data class Project(
    val version: Int = 1,
    val name: String,
    val brightness: Int = 50,
    val banks: List<Bank> = List(BadgeLimits.BANKS) { Bank() },
) {
    /**
     * The first rule this project breaks, as text for the user, or null when it can be drawn:
     * eight banks, a brightness the badge has, a known mode and speed in every bank, and no message
     * longer than the editor allows. Whether it fits in the badge's memory is the budget's call,
     * not this check's. A file can hold anything, so whatever reads one checks this before using
     * the project.
     */
    fun firstProblem(): String? {
        if (banks.size != BadgeLimits.BANKS) return "a project has ${BadgeLimits.BANKS} banks, got ${banks.size}"
        if (brightness !in BadgeLimits.BRIGHTNESS) return "brightness must be 25, 50, 75 or 100 %, got $brightness"
        banks.forEachIndexed { i, bank ->
            if (bank.mode !in BankMode.ALL) return "bank ${i + 1}: mode must be 0..8, got ${bank.mode}"
            if (bank.speed !in BadgeLimits.SPEEDS) return "bank ${i + 1}: speed must be 1..8, got ${bank.speed}"
            bank.messages.forEachIndexed { m, text ->
                val length = text.codePointCount(0, text.length)
                if (length > BadgeLimits.MESSAGE_CODE_POINTS) {
                    return "bank ${i + 1}, message ${m + 1}: at most ${BadgeLimits.MESSAGE_CODE_POINTS} characters, got $length"
                }
            }
        }
        return null
    }
}

/** Project files as JSON. Unknown fields are ignored, so files from a later version still open. */
object ProjectJson {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
        prettyPrintIndent = " "
    }

    fun encode(project: Project): String = json.encodeToString(Project.serializer(), project)

    fun decode(text: String): Project = json.decodeFromString(Project.serializer(), text)
}

/** The badge's fixed limits. */
object BadgeLimits {
    const val BANKS = 8
    const val HEADER_BYTES = 64
    const val ROWS = 11

    /** An animation frame and a single-message effect are 48 px wide; 44 of them are visible. */
    const val FRAME_WIDTH = 48

    /** Blank columns between two messages of a scrolling bank. */
    const val SCROLL_GAP = 18

    /** The longest message, in code points; the editor cuts there and a file over it is refused. */
    const val MESSAGE_CODE_POINTS = 1000

    /** 8 px per byte-column; (8192 - 64) / 11 rows = 738 byte-columns for all banks together. */
    const val MAX_BYTE_COLUMNS = (BadgeProtocol.MAX_BYTES - HEADER_BYTES) / ROWS
    const val MAX_FRAMES = MAX_BYTE_COLUMNS / (FRAME_WIDTH / 8)

    /** Brightness in percent and the header byte that selects it. */
    val BRIGHTNESS_BYTE = mapOf(25 to 0x40, 50 to 0x20, 75 to 0x10, 100 to 0x00)
    val BRIGHTNESS = BRIGHTNESS_BYTE.keys.toList()
    val SPEEDS = 1..8
}
