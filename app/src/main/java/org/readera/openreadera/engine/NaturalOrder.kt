package org.readera.openreadera.engine

/** Case-insensitive order that compares every run of digits by numeric value. */
internal object NaturalOrder : Comparator<String> {
    override fun compare(a: String, b: String): Int {
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            if (a[i] in '0'..'9' && b[j] in '0'..'9') {
                val endA = digitsEnd(a, i)
                val endB = digitsEnd(b, j)
                val numberA = a.substring(i, endA).trimStart('0')
                val numberB = b.substring(j, endB).trimStart('0')
                val order = compareValuesBy(numberA, numberB, { it.length }, { it })
                if (order != 0) return order
                i = endA
                j = endB
            } else {
                val order = a[i].lowercaseChar().compareTo(b[j].lowercaseChar())
                if (order != 0) return order
                i++
                j++
            }
        }
        val remaining = (a.length - i).compareTo(b.length - j)
        return if (remaining != 0) remaining else a.compareTo(b)
    }

    private fun digitsEnd(value: String, start: Int): Int {
        var end = start
        while (end < value.length && value[end] in '0'..'9') end++
        return end
    }
}
