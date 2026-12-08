package com.a3.multi_agent_backend.agent.run;

import java.math.BigDecimal;
import java.math.MathContext;
import java.text.Normalizer;
import java.util.regex.Pattern;

final class ChatArithmetic {
    private static final Pattern EXPRESSION = Pattern.compile(
            "^(?:请问|请算一下|计算|算一下)?[，,:：]?([0-9.+*/()×÷−-]+)(?:等于(?:几|多少|什么)|是多少|是几|等于|=)?[?？。！!]*$");

    private ChatArithmetic() {}

    static String answer(String text) {
        String normalized = Normalizer.normalize(text, Normalizer.Form.NFKC).replaceAll("\\s+", "");
        if (ChatPlanningDate.bareCalendar(normalized)) return null;
        var match = EXPRESSION.matcher(normalized);
        if (!match.matches()) return null;
        String expression = match.group(1).replace('×', '*').replace('÷', '/').replace('−', '-');
        if (expression.length() > 64 || !expression.substring(1).matches(".*[+*/-].*")) return null;
        try {
            var parser = new Parser(expression);
            var value = parser.sum();
            return parser.index == expression.length() ? value.stripTrailingZeros().toPlainString() : null;
        } catch (ArithmeticException undefined) {
            return "除数不能为 0。";
        } catch (IllegalArgumentException malformed) {
            return null;
        }
    }

    private static final class Parser {
        private final String expression;
        private int index;

        Parser(String expression) { this.expression = expression; }

        BigDecimal sum() {
            var result = product();
            while (true) {
                if (take('+')) result = result.add(product());
                else if (take('-')) result = result.subtract(product());
                else return result;
            }
        }

        BigDecimal product() {
            var result = operand();
            while (true) {
                if (take('*')) result = result.multiply(operand());
                else if (take('/')) result = result.divide(operand(), MathContext.DECIMAL128);
                else return result;
            }
        }

        BigDecimal operand() {
            if (take('-')) return operand().negate();
            if (take('+')) return operand();
            if (take('(')) {
                var value = sum();
                if (!take(')')) throw new IllegalArgumentException();
                return value;
            }
            int start = index;
            while (index < expression.length() && "0123456789.".indexOf(expression.charAt(index)) >= 0) index++;
            return new BigDecimal(expression.substring(start, index));
        }

        private boolean take(char symbol) {
            if (index >= expression.length() || expression.charAt(index) != symbol) return false;
            index++;
            return true;
        }
    }
}
