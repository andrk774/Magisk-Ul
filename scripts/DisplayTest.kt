package com.topjohnwu.magisk.ui

fun main() {
    for (bits in 0..15) for (scale in 0..2) {
        val x = DisplayOptions(bits and 1 != 0, bits and 2 != 0, bits and 4 != 0, bits and 8 != 0, scale)
        check(DisplayOptions.decode(x.encode()) == x)
    }
    val example = DisplayOptions().encode()
    for (bad in listOf("", "a".repeat(10000), example + "|more", example.dropLast(1) + "3",
        example.replace("false", "0"), example.replace("v1", "v2"), example.dropLast(1) + "-1")) {
        check(DisplayOptions.decode(bad) == null)
    }
    println("48 valid display backups and 7 invalid inputs OK")
    for (width in listOf(320, 480, 600, 839, 840, 1200)) {
        check(useTwoColumns(width >= 840, false, 1f) == (width >= 840))
        check(!useTwoColumns(width >= 840, false, 1.5f))
        check(useTwoColumns(width >= 840, true, 1.2f))
    }
    val name = "Название • العربية ".repeat(5000)
    val items = List(100000) { if (it == 99999) name else "" }
    check(choiceLabel(items, 99999) == name)
    check(choiceLabel(items, -1).isEmpty() && choiceLabel(items, items.size).isEmpty())
    check(choiceLabel(emptyList(), 0).isEmpty())
    println("18 column decisions and long/invalid menu selections OK")
}
