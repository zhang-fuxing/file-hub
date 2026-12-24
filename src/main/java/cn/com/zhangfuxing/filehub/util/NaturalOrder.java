package cn.com.zhangfuxing.filehub.util;

import java.util.Comparator;

/**
 * 文件名自然排序：数字段按数值比较，其它字符忽略大小写比较，最后用原始字符串保证稳定顺序。
 * 例如 c1, c2, c3, c12, c23, c33（而不是字典序的 c1, c12, c2, c23, c3, c33）。
 */
public final class NaturalOrder {

    public static final Comparator<String> COMPARATOR = NaturalOrder::compare;

    private NaturalOrder() {
    }

    public static int compare(String left, String right) {
        if (left == right) {
            return 0;
        }
        if (left == null) {
            return -1;
        }
        if (right == null) {
            return 1;
        }
        int i = 0;
        int j = 0;
        int leftLength = left.length();
        int rightLength = right.length();
        while (i < leftLength && j < rightLength) {
            char leftChar = left.charAt(i);
            char rightChar = right.charAt(j);
            boolean leftDigit = isAsciiDigit(leftChar);
            boolean rightDigit = isAsciiDigit(rightChar);
            if (leftDigit && rightDigit) {
                int leftStart = i;
                while (i < leftLength && isAsciiDigit(left.charAt(i))) {
                    i++;
                }
                int rightStart = j;
                while (j < rightLength && isAsciiDigit(right.charAt(j))) {
                    j++;
                }
                int leftSignificant = leftStart;
                while (leftSignificant < i - 1 && left.charAt(leftSignificant) == '0') {
                    leftSignificant++;
                }
                int rightSignificant = rightStart;
                while (rightSignificant < j - 1 && right.charAt(rightSignificant) == '0') {
                    rightSignificant++;
                }
                int leftDigits = i - leftSignificant;
                int rightDigits = j - rightSignificant;
                if (leftDigits != rightDigits) {
                    return Integer.compare(leftDigits, rightDigits);
                }
                for (int k = 0; k < leftDigits; k++) {
                    char leftDigitChar = left.charAt(leftSignificant + k);
                    char rightDigitChar = right.charAt(rightSignificant + k);
                    if (leftDigitChar != rightDigitChar) {
                        return Character.compare(leftDigitChar, rightDigitChar);
                    }
                }
                int leftRawDigits = i - leftStart;
                int rightRawDigits = j - rightStart;
                if (leftRawDigits != rightRawDigits) {
                    return Integer.compare(leftRawDigits, rightRawDigits);
                }
                continue;
            }
            if (leftChar != rightChar) {
                char leftLower = Character.toLowerCase(leftChar);
                char rightLower = Character.toLowerCase(rightChar);
                if (leftLower != rightLower) {
                    return Character.compare(leftLower, rightLower);
                }
            }
            i++;
            j++;
        }
        if (i < leftLength) {
            return 1;
        }
        if (j < rightLength) {
            return -1;
        }
        return left.compareTo(right);
    }

    private static boolean isAsciiDigit(char value) {
        return value >= '0' && value <= '9';
    }
}
