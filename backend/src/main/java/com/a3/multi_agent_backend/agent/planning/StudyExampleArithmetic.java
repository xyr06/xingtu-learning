package com.a3.multi_agent_backend.agent.planning;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.regex.Pattern;

/** Checks explicit arithmetic and labelled accounting entries before publication. */
final class StudyExampleArithmetic {
    private static final String NUMBER = "(?:[0-9]{1,3}(?:,[0-9]{3})+|[0-9]+)(?:\\.[0-9]+)?";
    private static final String LABEL = "[\\p{L} ]{0,22}";
    private static final String TERM = LABEL + NUMBER + "(?:\\s*元)?";
    private static final String EXPRESSION = "[+\\-]?\\s*" + TERM + "(?:\\s*[+\\-]\\s*" + TERM + ")*";
    // Look ahead so both equal signs in a chained calculation get checked.
    private static final Pattern EQUATION = Pattern.compile(
            "(?<![0-9.,+\\-])(?=(" + EXPRESSION + ")\\s*=\\s*(" + EXPRESSION + ")(?![0-9.]))");
    private static final Pattern VALUE = Pattern.compile("([+\\-]?)\\s*" + LABEL + "(" + NUMBER + ")");
    private static final Pattern ENTRY_AMOUNT = Pattern.compile("(" + NUMBER + ")(?:\\s*元)?\\s*(?=[,，]|$)");
    private static final String SIDE = "(?:借方|贷方|借|贷)\\s*:";
    private static final Pattern ENTRY = Pattern.compile("(?m)(借方|贷方|借|贷)\\s*:\\s*(.*?)(?="
            + "(?:[,;，； ]\\s*)?" + SIDE + "|[;；。\\r\\n]|$)");

    private StudyExampleArithmetic() {}

    static boolean consistent(String content) {
        String text = Normalizer.normalize(content, Normalizer.Form.NFKC).replace('−', '-');
        // Consume each full left side before checking the next equality in the chain.
        int next = 0;
        var equations = EQUATION.matcher(text);
        while (equations.find(next)) {
            String left = equations.group(1);
            String right = equations.group(2);
            if (total(left).compareTo(total(right)) != 0) return false;
            next = equations.end(1) + 1;
        }
        var entries = ENTRY.matcher(text);
        BigDecimal debit = BigDecimal.ZERO;
        BigDecimal credit = BigDecimal.ZERO;
        boolean hasDebit = false;
        boolean hasCredit = false;
        while (entries.find()) {
            boolean isDebit = entries.group(1).startsWith("借");
            var amounts = ENTRY_AMOUNT.matcher(entries.group(2));
            if (!amounts.find()) continue;
            BigDecimal amount = number(amounts.group(1));
            while (amounts.find()) amount = amount.add(number(amounts.group(1)));
            if (isDebit && hasDebit && hasCredit) {
                if (debit.compareTo(credit) != 0) return false;
                debit = BigDecimal.ZERO;
                credit = BigDecimal.ZERO;
                hasCredit = false;
            }
            if (isDebit) {
                debit = debit.add(amount);
                hasDebit = true;
            } else {
                credit = credit.add(amount);
                hasCredit = true;
            }
        }
        return !hasDebit || !hasCredit || debit.compareTo(credit) == 0;
    }

    private static BigDecimal total(String expression) {
        BigDecimal total = BigDecimal.ZERO;
        var values = VALUE.matcher(expression);
        while (values.find()) {
            BigDecimal value = number(values.group(2));
            total = total.add("-".equals(values.group(1)) ? value.negate() : value);
        }
        return total;
    }

    private static BigDecimal number(String value) {
        return new BigDecimal(value.replace(",", ""));
    }
}
