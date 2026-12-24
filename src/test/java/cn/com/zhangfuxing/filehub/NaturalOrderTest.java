package cn.com.zhangfuxing.filehub;

import cn.com.zhangfuxing.filehub.util.NaturalOrder;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class NaturalOrderTest {

    @Test
    void sortsNumericSegmentsByNumericValue() {
        List<String> names = new ArrayList<>(List.of("c1", "c2", "c3", "c12", "c23", "c33", "C4", "c001"));
        names.sort(NaturalOrder.COMPARATOR);
        assertThat(names).containsExactly("c1", "c001", "c2", "c3", "C4", "c12", "c23", "c33");
    }

    @Test
    void handlesEmbeddedNumbersAndPrefixes() {
        List<String> names = new ArrayList<>(List.of(
                "第10集.mp4", "第2集.mp4", "第1集.mp4", "abc", "abc2", "abc10", "abc1a", "abc1b"));
        names.sort(NaturalOrder.COMPARATOR);
        assertThat(names).containsExactly(
                "abc", "abc1a", "abc1b", "abc2", "abc10", "第1集.mp4", "第2集.mp4", "第10集.mp4");
    }

    @Test
    void nullAndEqualValuesAreStable() {
        assertThat(NaturalOrder.compare(null, "a")).isNegative();
        assertThat(NaturalOrder.compare("a", null)).isPositive();
        assertThat(NaturalOrder.compare("same", "same")).isZero();
        assertThat(NaturalOrder.compare("a", "A")).isNotZero();
    }
}
