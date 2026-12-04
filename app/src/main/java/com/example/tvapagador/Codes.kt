package com.example.tvapagador

class IrCode(val brand: String, val label: String, val freq: Int, val pattern: IntArray) {
    val durationMs: Int get() = pattern.sum() / 1000
}

/**
 * Base de códigos de "power" (alterna encendido/apagado).
 * Cada patrón son microsegundos alternando: marca (IR encendido), espacio, marca...
 */
object Codes {
    const val ALL = "Todas las marcas"
    const val SWEEP = "Barrido NEC (miles de códigos, lento)"
    private const val GENERIC = "NEC genéricos (TCL, Hisense, Xiaomi...)"

    // ---------- Codificadores ----------

    /** Protocolos de distancia de pulso (NEC, Samsung...): bytes enviados LSB primero. */
    private fun pulseDistance(bytes: IntArray, hm: Int, hs: Int, bm: Int, s0: Int, s1: Int): IntArray {
        val l = ArrayList<Int>()
        l.add(hm); l.add(hs)
        for (b in bytes) for (i in 0..7) {
            l.add(bm)
            l.add(if ((b shr i) and 1 == 1) s1 else s0)
        }
        l.add(bm)
        return l.toIntArray()
    }

    private fun nec(addr: Int, cmd: Int) = pulseDistance(
        intArrayOf(addr and 0xFF, addr.inv() and 0xFF, cmd and 0xFF, cmd.inv() and 0xFF),
        9000, 4500, 560, 560, 1690
    )

    private fun samsung(addr: Int, cmd: Int) = pulseDistance(
        intArrayOf(addr and 0xFF, addr and 0xFF, cmd and 0xFF, cmd.inv() and 0xFF),
        4500, 4500, 560, 560, 1690
    )

    private fun sony(bits: Int, addr: Int, cmd: Int): IntArray {
        val v = (cmd and 0x7F) or (addr shl 7)
        val l = ArrayList<Int>()
        l.add(2400); l.add(600)
        for (i in 0 until bits) {
            l.add(if ((v shr i) and 1 == 1) 1200 else 600)
            l.add(600)
        }
        val pad = 45000 - l.sum()
        if (pad > 0) l[l.size - 1] = l[l.size - 1] + pad
        return l.toIntArray()
    }

    private fun panasonic(addr: Int, data: Long): IntArray {
        val l = ArrayList<Int>()
        l.add(3456); l.add(1728)
        for (i in 15 downTo 0) {
            l.add(432); l.add(if ((addr shr i) and 1 == 1) 1296 else 432)
        }
        for (i in 31 downTo 0) {
            l.add(432); l.add(if (((data shr i) and 1L) == 1L) 1296 else 432)
        }
        l.add(432)
        return l.toIntArray()
    }

    /** Convierte medias-celdas (true = marca) en un patrón alternado que empieza por marca. */
    private fun manchester(halves: List<Boolean>, t: Int): IntArray {
        val out = ArrayList<Int>()
        var i = 0
        while (i < halves.size && !halves[i]) i++
        while (i < halves.size) {
            val lvl = halves[i]
            var n = 0
            while (i < halves.size && halves[i] == lvl) { n++; i++ }
            out.add(n * t)
        }
        return out.toIntArray()
    }

    private fun rc5(addr: Int, cmd: Int, toggle: Int): IntArray {
        val bits = ArrayList<Int>()
        bits.add(1); bits.add(1); bits.add(toggle)
        for (i in 4 downTo 0) bits.add((addr shr i) and 1)
        for (i in 5 downTo 0) bits.add((cmd shr i) and 1)
        val h = ArrayList<Boolean>()
        for (b in bits) {
            if (b == 1) { h.add(false); h.add(true) } else { h.add(true); h.add(false) }
        }
        return manchester(h, 889)
    }

    private fun rc6(addr: Int, cmd: Int, toggle: Int): IntArray {
        val h = ArrayList<Boolean>()
        repeat(6) { h.add(true) }
        repeat(2) { h.add(false) }
        fun bit(b: Int, w: Int = 1) {
            repeat(w) { h.add(b == 1) }
            repeat(w) { h.add(b != 1) }
        }
        bit(1)                       // bit de inicio
        bit(0); bit(0); bit(0)       // modo 0
        bit(toggle, 2)               // bit de trailer/toggle (doble ancho)
        for (i in 7 downTo 0) bit((addr shr i) and 1)
        for (i in 7 downTo 0) bit((cmd shr i) and 1)
        return manchester(h, 444)
    }

    /** Concatena tramas separadas por un hueco, manteniendo la alternancia marca/espacio. */
    private fun rep(frames: List<IntArray>, gap: Int): IntArray {
        val l = ArrayList<Int>()
        for ((i, f) in frames.withIndex()) {
            for (x in f) l.add(x)
            if (i < frames.size - 1) {
                if (l.size % 2 == 0) l[l.size - 1] = l[l.size - 1] + gap else l.add(gap)
            }
        }
        return l.toIntArray()
    }

    private fun twice(f: IntArray) = rep(listOf(f, f), 40000)

    // ---------- Base de códigos ----------

    val all: List<IrCode> by lazy {
        val list = ArrayList<IrCode>()

        // Samsung
        list.add(IrCode("Samsung", "Power", 38000, rep(listOf(samsung(7, 2), samsung(7, 2), samsung(7, 2)), 40000)))

        // LG (también Vizio y otras NEC 04/08)
        list.add(IrCode("LG / Vizio", "Power", 38000, twice(nec(0x04, 0x08))))
        list.add(IrCode("LG / Vizio", "Power ON", 38000, twice(nec(0x04, 0xC4))))

        // Sony
        list.add(IrCode("Sony", "Power 12 bits", 40000, rep(listOf(sony(12, 1, 21), sony(12, 1, 21), sony(12, 1, 21)), 0)))
        list.add(IrCode("Sony", "Power 15 bits", 40000, rep(listOf(sony(15, 1, 21), sony(15, 1, 21), sony(15, 1, 21)), 0)))

        // Philips
        list.add(IrCode("Philips", "Power RC5", 36000, rep(listOf(rc5(0, 12, 0), rc5(0, 12, 1)), 89000)))
        list.add(IrCode("Philips", "Power RC6", 36000, rep(listOf(rc6(0, 12, 0), rc6(0, 12, 1)), 80000)))

        // Panasonic
        list.add(IrCode("Panasonic", "Power", 37000, twice(panasonic(0x4004, 0x0100BCBDL))))

        // Toshiba (y marcas que lo usan, como Insignia)
        list.add(IrCode("Toshiba", "Power", 38000, twice(nec(0x40, 0x12))))

        // NEC genéricos: direcciones y comandos de power habituales
        val addrs = intArrayOf(0x00, 0x01, 0x02, 0x03, 0x08, 0x10, 0x18, 0x20, 0x40, 0x50, 0x7F, 0x80, 0xBF, 0xFF)
        val cmds = intArrayOf(0x08, 0x02, 0x12, 0x1C, 0x0C, 0x40, 0x00, 0x01, 0x10, 0x45, 0x18, 0x0A)
        for (a in addrs) for (c in cmds) {
            list.add(IrCode(GENERIC, "NEC 0x%02X / 0x%02X".format(a, c), 38000, nec(a, c)))
        }
        list
    }

    private val sweepList: List<IrCode> by lazy {
        val cmds = intArrayOf(0x08, 0x02, 0x12, 0x1C, 0x0C, 0x40, 0x00, 0x01, 0x10, 0x45, 0x18, 0x0A)
        val list = ArrayList<IrCode>()
        for (c in cmds) for (a in 0..255) {
            list.add(IrCode(SWEEP, "NEC addr 0x%02X cmd 0x%02X".format(a, c), 38000, nec(a, c)))
        }
        list
    }

    fun brands(): List<String> = listOf(ALL) + all.map { it.brand }.distinct() + SWEEP

    fun forBrand(brand: String): List<IrCode> = when (brand) {
        ALL -> all
        SWEEP -> sweepList
        else -> all.filter { it.brand == brand }
    }
}
