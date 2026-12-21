package com.a3.multi_agent_backend.service.agent;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.regex.Pattern;

final class AgentJsonSanitizer {

    private static final Pattern JSON_NUMBER = Pattern.compile(
            "-?(?:0|[1-9]\\d*)(?:\\.\\d+)?(?:[eE][+-]?\\d+)?"
    );

    private AgentJsonSanitizer() {
    }

    /**
     * Repairs a narrow class of model output errors:
     * bare scalar text used as an object value or array item.
     */
    static String quoteBareStringValues(String json) {
        if (json == null || json.isBlank()) {
            return json;
        }

        StringBuilder result = new StringBuilder(json.length() + 32);
        Deque<Character> containers = new ArrayDeque<>();
        boolean inString = false;
        boolean escaped = false;

        for (int i = 0; i < json.length(); i++) {
            char current = json.charAt(i);
            result.append(current);

            if (inString) {
                if (escaped) {
                    escaped = false;
                } else if (current == '\\') {
                    escaped = true;
                } else if (current == '"') {
                    inString = false;
                }
                continue;
            }

            if (current == '"') {
                inString = true;
                continue;
            }
            if (current == '{' || current == '[') {
                containers.push(current);
            } else if (current == '}' || current == ']') {
                if (!containers.isEmpty()) {
                    containers.pop();
                }
            }

            boolean objectValue = current == ':';
            boolean arrayValue = (current == '[' || current == ',')
                    && !containers.isEmpty()
                    && containers.peek() == '[';
            if (!objectValue && !arrayValue) {
                continue;
            }

            int valueStart = i + 1;
            while (valueStart < json.length() && Character.isWhitespace(json.charAt(valueStart))) {
                result.append(json.charAt(valueStart));
                valueStart++;
            }
            if (valueStart >= json.length()) {
                i = valueStart - 1;
                continue;
            }

            char first = json.charAt(valueStart);
            if (first == '"' || first == '{' || first == '[' || first == '}' || first == ']') {
                i = valueStart - 1;
                continue;
            }

            int valueEnd = valueStart;
            while (valueEnd < json.length()) {
                char valueChar = json.charAt(valueEnd);
                if (valueChar == ',' || valueChar == '}' || valueChar == ']'
                        || valueChar == '\r' || valueChar == '\n') {
                    break;
                }
                valueEnd++;
            }

            String rawValue = json.substring(valueStart, valueEnd).trim();
            if (rawValue.isEmpty()) {
                i = valueStart - 1;
                continue;
            }

            if (isJsonLiteral(rawValue)) {
                result.append(json, valueStart, valueEnd);
            } else {
                result.append('"').append(escapeJsonString(rawValue)).append('"');
                int trailingWhitespaceStart = valueEnd;
                while (trailingWhitespaceStart > valueStart
                        && Character.isWhitespace(json.charAt(trailingWhitespaceStart - 1))) {
                    trailingWhitespaceStart--;
                }
                result.append(json, trailingWhitespaceStart, valueEnd);
            }
            i = valueEnd - 1;
        }
        return result.toString();
    }

    private static boolean isJsonLiteral(String value) {
        return "true".equals(value)
                || "false".equals(value)
                || "null".equals(value)
                || JSON_NUMBER.matcher(value).matches();
    }

    private static String escapeJsonString(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
