package com.arend.freedom.tools.bluetooth

enum class Kind { CLASSIC, BLE, DUAL, UNKNOWN }

/** How a BLE device chose its address. Only the public ones carry the maker's prefix. */
enum class AddressKind { PUBLIC, STATIC, RESOLVABLE, NON_RESOLVABLE }

/** What the radio said about a BLE advertisement, besides its bytes. Null: Android didn't say. */
data class Radio(val connectable: Boolean?, val primaryPhy: Int?, val secondaryPhy: Int?, val txPower: Int?)

/** A device that answered or announced itself since the scan started. */
class Nearby(
    val mac: String,
    val name: String? = null,
    val seenClassic: Boolean = false,
    val seenBle: Boolean = false,
    /** What Android knows about the device, which may be more than what this scan saw. */
    val androidKind: Kind = Kind.UNKNOWN,
    /** Only known since Android 15. */
    val randomAddress: Boolean? = null,
    val paired: Boolean = false,
    /** In dBm. Null: the device was found without a reading. */
    val rssi: Int? = null,
    val firstSeen: Long = 0,
    val lastSeen: Long = 0,
    /** How many times it was heard. */
    val count: Int = 0,
    /** Class of Device, only in classic Bluetooth. */
    val deviceClass: Int? = null,
    /** Everything announced so far; a device can spread its services over several advertisements. */
    val services: Set<String> = emptySet(),
    /** The latest advertisement, raw. */
    val advert: ByteArray? = null,
    val radio: Radio? = null,
) {
    val kind: Kind
        get() {
            val classic = seenClassic || androidKind == Kind.CLASSIC || androidKind == Kind.DUAL
            val ble = seenBle || androidKind == Kind.BLE || androidKind == Kind.DUAL
            return when {
                classic && ble -> Kind.DUAL
                classic -> Kind.CLASSIC
                ble -> Kind.BLE
                else -> Kind.UNKNOWN
            }
        }

    /** This device plus what was just heard from it. What [new] doesn't know stays as it was. */
    fun plus(new: Nearby) = Nearby(
        mac = mac,
        name = new.name ?: name,
        seenClassic = seenClassic || new.seenClassic,
        seenBle = seenBle || new.seenBle,
        androidKind = if (new.androidKind == Kind.UNKNOWN) androidKind else new.androidKind,
        randomAddress = new.randomAddress ?: randomAddress,
        paired = new.paired,
        rssi = new.rssi ?: rssi,
        firstSeen = firstSeen,
        lastSeen = new.lastSeen,
        count = count + new.count,
        deviceClass = new.deviceClass ?: deviceClass,
        services = services + new.services,
        advert = new.advert ?: advert,
        radio = new.radio ?: radio,
    )

    /**
     * The kind of address, given whether its prefix has a registered owner. Before Android 15 the system
     * doesn't tell random addresses apart, so a prefix that nobody registered is what gives them away.
     * Being dual proves nothing: Android says that of phones that announce themselves with a random address.
     */
    fun addressKind(hasMaker: Boolean): AddressKind? = when {
        randomAddress == false || kind == Kind.CLASSIC -> AddressKind.PUBLIC
        kind == Kind.UNKNOWN -> null
        randomAddress == null && hasMaker -> AddressKind.PUBLIC
        else -> when (mac.substringBefore(':').toInt(16) shr 6) {
            3 -> AddressKind.STATIC
            1 -> AddressKind.RESOLVABLE
            0 -> AddressKind.NON_RESOLVABLE
            // Reserved for no kind of random address.
            else -> null
        }
    }

    companion object {
        /** Classic devices are only heard about every 15 seconds or so. */
        const val STALE_MS = 30_000L
    }
}

/** Strongest first. The ones not heard for a while go last: their signal says nothing about now. */
fun Collection<Nearby>.bySignal(now: Long): List<Nearby> = sortedWith(
    compareBy<Nearby> { now - it.lastSeen > Nearby.STALE_MS }
        .thenByDescending { it.rssi ?: Int.MIN_VALUE }
        .thenBy { it.mac },
)

/**
 * Android silently ignores an app that starts more than 5 BLE scans in 30 seconds.
 * This tells how long to wait so that the next one works.
 */
class StartLimit(private val starts: Int = 5, private val windowMs: Long = 31_000) {
    private val times = ArrayDeque<Long>()

    fun waitMs(now: Long): Long {
        while (times.isNotEmpty() && now - times.first() >= windowMs) times.removeFirst()
        return if (times.size < starts) 0 else windowMs - (now - times.first())
    }

    fun started(now: Long) { times += now }
}
