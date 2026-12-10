package com.tuorg.vtt.dice;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class DiceExpressionTest {

    @Test
    void advantageKeepsTheHigherAndDisadvantageTheLower() {
        DiceExpression d20 = DiceExpression.parse("d20+3");
        assertThat(d20.singleD20()).isTrue();
        assertThat(DiceExpression.parse("2d20").singleD20()).isFalse();
        for (int i = 0; i < 200; i++) {
            for (String mode : List.of("advantage", "disadvantage")) {
                Map<String, Object> r = d20.rollWith(mode);
                @SuppressWarnings("unchecked")
                Map<String, Object> term = ((List<Map<String, Object>>) r.get("terms")).getFirst();
                @SuppressWarnings("unchecked")
                List<Integer> values = (List<Integer>) term.get("values");
                int expected = mode.equals("advantage") ? Math.max(values.get(0), values.get(1)) : Math.min(values.get(0), values.get(1));
                assertThat(values).hasSize(2).allMatch(v -> v >= 1 && v <= 20);
                assertThat(term.get("kept")).isEqualTo(expected);
                assertThat(r.get("total")).isEqualTo(expected + 3);
                assertThat(r.get("mode")).isEqualTo(mode);
            }
        }
    }

    @Test
    void parsesTheGrammar() {
        assertThat(DiceExpression.parse("d20")).isEqualTo(new DiceExpression(1, 20, 0));
        assertThat(DiceExpression.parse("D20")).isEqualTo(new DiceExpression(1, 20, 0));
        assertThat(DiceExpression.parse(" 2d6+3 ")).isEqualTo(new DiceExpression(2, 6, 3));
        assertThat(DiceExpression.parse("1d8-1")).isEqualTo(new DiceExpression(1, 8, -1));
        assertThat(DiceExpression.parse("100d100+999")).isEqualTo(new DiceExpression(100, 100, 999));
        assertThat(DiceExpression.parse("d10")).isEqualTo(new DiceExpression(1, 10, 0));
        assertThat(DiceExpression.parse("d100")).isEqualTo(new DiceExpression(1, 100, 0));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "  ", "d", "d7", "d3", "0d6", "101d6", "1d20+1000", "2d6+1d8", "2d6 + 3", "d20+", "d20++3",
            "1d20kh1", "-d20", "1.5d6", "d20; DROP TABLE", "d20\n+3x", "dd20", "1d0"})
    void rejectsEverythingElse(String bad) {
        assertThat(DiceExpression.parse(bad)).isNull();
    }

    @Test
    void rejectsNullAndOverlongInput() {
        assertThat(DiceExpression.parse(null)).isNull();
        assertThat(DiceExpression.parse("1".repeat(101) + "d6")).isNull();
    }

    @SuppressWarnings("unchecked")
    @Test
    void rollStaysInRangeAndTotalsAreConsistent() {
        DiceExpression e = new DiceExpression(3, 6, 2);
        Set<Integer> seen = new HashSet<>();
        for (int i = 0; i < 3000; i++) {
            Map<String, Object> r = e.roll();
            List<Integer> values = (List<Integer>) ((Map<String, Object>) ((List<?>) r.get("terms")).get(0)).get("values");
            assertThat(values).hasSize(3).allMatch(v -> v >= 1 && v <= 6);
            assertThat(r.get("modifier")).isEqualTo(2);
            assertThat(r.get("total")).isEqualTo(values.stream().mapToInt(Integer::intValue).sum() + 2);
            seen.addAll(values);
        }
        assertThat(seen).containsExactlyInAnyOrder(1, 2, 3, 4, 5, 6); // salen todas las caras
    }

    @SuppressWarnings("unchecked")
    @Test
    void d20ReachesBothEndsAndIsRoughlyUniform() {
        DiceExpression e = new DiceExpression(1, 20, 0);
        int[] counts = new int[21];
        int n = 40_000;
        for (int i = 0; i < n; i++) {
            counts[(int) ((List<Integer>) ((Map<String, Object>) ((List<?>) e.roll().get("terms")).get(0)).get("values")).get(0)]++;
        }
        for (int face = 1; face <= 20; face++) {
            assertThat(counts[face]).as("cara " + face).isBetween((int) (n / 20 * 0.85), (int) (n / 20 * 1.15)); // ±15 %
        }
    }
}
