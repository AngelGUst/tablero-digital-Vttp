package com.tuorg.vtt.dice;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Expresión de dados del MVP (contracts.md §10.1): {@code [N]dS[+|-Z]} con N 1..100,
 * S en {4,6,8,10,12,20,100} y Z 0..999. Un solo grupo de dados.
 */
public record DiceExpression(int count, int sides, int modifier) {

    private static final Pattern GRAMMAR = Pattern.compile("^(\\d{1,3})?[dD](4|6|8|10|12|20|100)(?:([+-])(\\d{1,3}))?$");
    private static final SecureRandom RANDOM = new SecureRandom(); // compartido: es seguro entre hilos

    /** @return la expresión, o {@code null} si no cumple la gramática. */
    public static DiceExpression parse(String raw) {
        if (raw == null || raw.length() > 100) return null;
        Matcher m = GRAMMAR.matcher(raw.trim());
        if (!m.matches()) return null;
        int count = m.group(1) == null ? 1 : Integer.parseInt(m.group(1));
        if (count < 1 || count > 100) return null;
        int mod = 0;
        if (m.group(3) != null) {
            mod = Integer.parseInt(m.group(4));
            if (m.group(3).equals("-")) mod = -mod;
        }
        return new DiceExpression(count, Integer.parseInt(m.group(2)), mod);
    }

    /** Ventaja y desventaja solo tienen sentido con un único d20. */
    public boolean singleD20() { return count == 1 && sides == 20; }

    /**
     * Ventaja ({@code advantage}) o desventaja ({@code disadvantage}): dos d20 y se queda el mayor o el menor.
     * {@code values} lleva los dos; {@code kept} el que cuenta y {@code mode} cuál se pidió.
     */
    public Map<String, Object> rollWith(String mode) {
        int a = RANDOM.nextInt(20) + 1, b = RANDOM.nextInt(20) + 1;
        int kept = "advantage".equals(mode) ? Math.max(a, b) : Math.min(a, b);
        Map<String, Object> term = new LinkedHashMap<>();
        term.put("sides", 20);
        term.put("values", List.of(a, b));
        term.put("kept", kept);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("terms", List.of(term));
        result.put("modifier", modifier);
        result.put("total", kept + modifier);
        result.put("mode", mode);
        return result;
    }

    /** Tira los dados: {@code terms}, {@code modifier} y {@code total} (§5.7). */
    public Map<String, Object> roll() {
        List<Integer> values = new ArrayList<>(count);
        int sum = 0;
        for (int i = 0; i < count; i++) {
            int v = RANDOM.nextInt(sides) + 1; // sin sesgo de módulo
            values.add(v);
            sum += v;
        }
        Map<String, Object> term = new LinkedHashMap<>();
        term.put("sides", sides);
        term.put("values", values);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("terms", List.of(term));
        result.put("modifier", modifier);
        result.put("total", sum + modifier);
        return result;
    }
}
