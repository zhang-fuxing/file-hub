package cn.com.zhangfuxing.filehub.desktop.util

/**
 * 自然排序：数字段按数值比较，其它字符忽略大小写比较，最后按原始字符串保证稳定顺序。
 * 例如 c1, c2, c3, c12, c23, c33。
 */
object NaturalOrder : Comparator<String> {
    override fun compare(left: String?, right: String?): Int {
        if (left === right) return 0
        if (left == null) return -1
        if (right == null) return 1
        var i = 0
        var j = 0
        while (i < left.length && j < right.length) {
            val leftChar = left[i]
            val rightChar = right[j]
            val leftDigit = leftChar in '0'..'9'
            val rightDigit = rightChar in '0'..'9'
            if (leftDigit && rightDigit) {
                val leftStart = i
                while (i < left.length && left[i] in '0'..'9') i++
                val rightStart = j
                while (j < right.length && right[j] in '0'..'9') j++
                var leftSignificant = leftStart
                while (leftSignificant < i - 1 && left[leftSignificant] == '0') leftSignificant++
                var rightSignificant = rightStart
                while (rightSignificant < j - 1 && right[rightSignificant] == '0') rightSignificant++
                val leftDigits = i - leftSignificant
                val rightDigits = j - rightSignificant
                if (leftDigits != rightDigits) return leftDigits.compareTo(rightDigits)
                for (k in 0 until leftDigits) {
                    val l = left[leftSignificant + k]
                    val r = right[rightSignificant + k]
                    if (l != r) return l.compareTo(r)
                }
                val leftRawDigits = i - leftStart
                val rightRawDigits = j - rightStart
                if (leftRawDigits != rightRawDigits) return leftRawDigits.compareTo(rightRawDigits)
                continue
            }
            if (leftChar != rightChar) {
                val leftLower = leftChar.lowercaseChar()
                val rightLower = rightChar.lowercaseChar()
                if (leftLower != rightLower) return leftLower.compareTo(rightLower)
            }
            i++
            j++
        }
        if (i < left.length) return 1
        if (j < right.length) return -1
        return left.compareTo(right)
    }
}
