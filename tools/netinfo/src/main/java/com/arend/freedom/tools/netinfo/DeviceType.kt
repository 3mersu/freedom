package com.arend.freedom.tools.netinfo

import java.text.Normalizer

/** Lower case and without accents, so that "câmera" and "Camera" are the same. */
internal fun String.plain(): String =
    Normalizer.normalize(this, Normalizer.Form.NFD).filter { Character.getType(it) != Character.NON_SPACING_MARK.toInt() }.lowercase()

/**
 * What a device seems to be. No device tells its type, so this is a guess from its names and its maker.
 * [words] are looked for in the names, [makers] are how the maker's name starts. Makers of very different
 * things (Samsung, Apple, Google…) are left out: better not to know than to be wrong.
 */
enum class DeviceType(words: String, makers: String) {
    PRINTER(
        "impressora|printer|epson|deskjet|laserjet|officejet|hp[0-9a-f]{6}|npi[0-9a-f]{6}|br[nw][0-9a-f]{12}",
        "seiko epson|canon|brother industries|lexmark|kyocera|ricoh|xerox|zebra tech",
    ),
    CAMERA(
        "camera|ipcam|webcam|cam|dvr|nvr|imou|ezviz|hikvision|dahua|baba eletronica",
        "hangzhou hikvision|zhejiang dahua|hangzhou huacheng|hangzhou ezviz|reolink|axis communications",
    ),
    TV(
        "tv|smart.?tv|android.?tv|google.?tv|apple.?tv|fire.?tv|redmi.?tv|tvbox|chromecast|roku|firestick|bravia|webos|" +
            "tizen|kodi|mi.?box|playstation|ps[345]|xbox|nintendo|soundbar|projetor|televisao",
        "roku|vizio|lg electronics|hisense|shenzhen skyworth|shenzhen chuangwei|tcl king|tpv|sony|nintendo|sonos|bose",
    ),
    COMPUTER(
        "galaxy.?book|redmi.?book|notebook|laptop|desktop|macbook|imac|mac|mbp|pc|computador|computer|thinkpad|ideapad|" +
            "servidor|server|nas|raspberry|ubuntu|debian|kali|fedora|windows|win",
        "dell|intel corporate|hp inc|hewlett packard|asustek|giga-byte|micro-star|lcfc|compal|quanta|wistron|elitegroup|" +
            "pegatron|raspberry pi|microsoft|lenovo",
    ),
    SMART_HOME(
        "lampada|luz|tomada|interruptor|alexa|echo|aspirador|robo|roomba|geladeira|ar.?condicionado|fechadura|sensor|" +
            "smart.?plug|bulb|light|esp|shelly|sonoff|tasmota|tuya|tapo|kasa|nest|wled|homepod",
        "espressif|tuya|amazon tech|bouffalo|gd midea|qingdao haier|shelly|signify|philips lighting|" +
            "irobot|beijing roborock|yeelink",
    ),
    NETWORK(
        "roteador|router|modem|repetidor|repeater|extensor|extender|mesh|gateway|deco|unifi|mikrotik|ap|ont|onu",
        "tp-link|cisco|zyxel|netis|sagemcom|arcadyan|askey|huawei tech|zte|d-link|netgear|routerboard|ubiquiti|" +
            "ruckus|shenzhen mercury|mercusys|tenda|fiberhome|eero|juniper|mitrastar|vantiva|technicolor|commscope",
    ),
    PHONE(
        "iphone|ipad|celular|telefone|smartphone|phone|tablet|galaxy|redmi|poco|moto|motorola|pixel|oneplus|realme|infinix|" +
            "xperia|zenfone|android|oppo|honor|cel",
        "motorola mobility|xiaomi comm|beijing xiaomi mobile|guangdong oppo|realme|vivo mobile|honor device|oneplus|tecno mobile|" +
            "infinix|itel|huawei device|hmd global|htc|tct mobile|shenzhen tinno|lg electronics (mobile",
    ),
    UNKNOWN("", "");

    private val makers = makers.split('|').filter { it.isNotEmpty() }

    /**
     * Words of up to four letters have to stand alone ("tv", "tv2", but not "tvzinha"). The longer ones may
     * have something glued after them ("iPhonedeAna").
     */
    private val words = words.plain().split('|').filter { it.isNotEmpty() }.takeIf { it.isNotEmpty() }?.let { list ->
        val (short, long) = list.partition { it.length <= 4 }
        Regex("(?<![a-z])(?:${(long + short.map { "$it(?![a-z])" }).joinToString("|")})")
    }

    companion object {
        /** The user's nickname counts more than anything: naming a device "TV da sala" also says what it is. */
        fun of(d: Device, nickname: String?, maker: String?, own: Boolean, gateway: Boolean): DeviceType =
            nickname?.let(::named)
                ?: PHONE.takeIf { own }
                ?: NETWORK.takeIf { gateway }
                // What follows the first dot is the network's name.
                ?: d.name?.substringBefore('.')?.let(::named)
                ?: maker?.let(::madeBy)
                // Phones are the ones that usually make up their address.
                ?: if (d.randomMac) PHONE else UNKNOWN

        /** The first word wins: a "tomada da TV" is a plug, not a TV. */
        private fun named(name: String): DeviceType? {
            val text = name.plain()
            return entries.mapNotNull { type -> type.words?.find(text)?.let { type to it.range.first } }
                .minByOrNull { it.second }?.first
        }

        /** The longest match wins, because LG's phones and TVs have different names in the registry. */
        private fun madeBy(maker: String): DeviceType? {
            val text = maker.plain()
            return entries.flatMap { type -> type.makers.filter(text::startsWith).map { type to it.length } }
                .maxByOrNull { it.second }?.first
        }
    }
}

/** A device with everything the list shows and searches about it. */
internal data class Entry(
    val device: Device,
    val nickname: String?,
    val maker: String?,
    val own: Boolean,
    val gateway: Boolean,
) {
    val type = DeviceType.of(device, nickname, maker, own, gateway)

    private val text = listOfNotNull(nickname, device.name, maker, Subnet.text(device.ip), device.mac).joinToString("\n").plain()
    private val macDigits = device.mac?.filter { it != ':' }?.lowercase().orEmpty()

    /** Every word has to be somewhere. The MAC can be typed with or without separators. */
    fun matches(query: String): Boolean = query.plain().split(' ').filter { it.isNotEmpty() }.all { word ->
        word in text || word.replace(Regex("[:-]"), "").let { it.isNotEmpty() && it in macDigits }
    }
}
