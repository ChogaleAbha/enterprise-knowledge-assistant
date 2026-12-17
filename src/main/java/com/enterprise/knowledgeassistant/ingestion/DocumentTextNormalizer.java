package com.enterprise.knowledgeassistant.ingestion;

import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

@Component
public class DocumentTextNormalizer {

    private static final Pattern HORIZONTAL_WHITESPACE = Pattern.compile("[\\t\\x0B\\f ]+");
    private static final Pattern WHITESPACE_AROUND_NEWLINES = Pattern.compile(" *\\n *");
    private static final Pattern EXCESS_NEWLINES = Pattern.compile("\\n{3,}");
    private static final Pattern OTHER_CONTROL_CHARACTERS = Pattern.compile("[\\p{Cc}&&[^\\n\\t]]");

    public String normalize(String text) {
        if (text == null || text.isBlank()) {
            return "";
        }
        String normalized = text.replace("\r\n", "\n").replace('\r', '\n').replace('\u0000', ' ');
        normalized = OTHER_CONTROL_CHARACTERS.matcher(normalized).replaceAll(" ");
        normalized = HORIZONTAL_WHITESPACE.matcher(normalized).replaceAll(" ");
        normalized = WHITESPACE_AROUND_NEWLINES.matcher(normalized).replaceAll("\n");
        normalized = EXCESS_NEWLINES.matcher(normalized).replaceAll("\n\n");
        return normalized.strip();
    }
}
