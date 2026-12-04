package com.tcmseek.ai.service;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class ModelReplyFilter {

    static final String NO_ANSWER = "模型未能生成完整回答，请重新提问。";

    private static final List<String> TAGS = List.of("<context>", "</context>", "<tool_call>", "</tool_call>");
    private static final Pattern TAG_PATTERN = Pattern.compile("<(/?)(context|tool_call)>", Pattern.CASE_INSENSITIVE);
    private static final Pattern EXPORT_NOTICE = Pattern.compile(
            "(?:完整(?:明细|结果|数据)(?:可|请|可以|可通过|请通过)?\\s*"
                    + "(?:点击\\s*)?(?:[“「`\\\"]?下载完整结果[”」`\\\"]?(?:按钮)?(?:查看)?"
                    + "|CSV\\s*下载)|(?:请|可)点击[“「`\\\"]?下载完整结果[”」`\\\"]?(?:按钮)?(?:查看)?)"
                    + "[。.!！]?", Pattern.CASE_INSENSITIVE);
    private static final String EXPORT_URL = "/(?:api/)?ai/exports/[a-zA-Z0-9_-]+";

    private String pendingTag = "";
    private String hiddenBlock;
    private boolean toolCall;

    static String clean(String reply) {
        if (reply == null) {
            return "";
        }
        ModelReplyFilter filter = new ModelReplyFilter();
        return filter.answer(filter.append(reply));
    }

    static String removeExportNotice(String reply) {
        return EXPORT_NOTICE.matcher(reply
                        .replaceAll("\\[[^]\\r\\n]*]\\(" + EXPORT_URL + "\\)", "")
                        .replaceAll("(?i)CSV[:：]\\s*" + EXPORT_URL, "")
                        .replaceAll(EXPORT_URL, ""))
                .replaceAll("");
    }

    String append(String chunk) {
        String content = pendingTag + chunk;
        pendingTag = "";
        int lastTag = content.lastIndexOf('<');
        if (lastTag >= 0 && isPartialTag(content, lastTag)) {
            pendingTag = content.substring(lastTag);
            content = content.substring(0, lastTag);
        }

        StringBuilder visible = new StringBuilder();
        Matcher matcher = TAG_PATTERN.matcher(content);
        int cursor = 0;
        while (matcher.find()) {
            String name = matcher.group(2);
            boolean closing = !matcher.group(1).isEmpty();
            if (hiddenBlock == null) {
                visible.append(content, cursor, matcher.start());
                if (!closing) {
                    hiddenBlock = name;
                    toolCall |= "tool_call".equalsIgnoreCase(name);
                }
            } else if (closing && hiddenBlock.equalsIgnoreCase(name)) {
                hiddenBlock = null;
            }
            cursor = matcher.end();
        }
        if (hiddenBlock == null) {
            visible.append(content, cursor, content.length());
        }
        return visible.toString();
    }

    String answer(String visible) {
        return toolCall ? "" : removeExportNotice(visible);
    }

    private static boolean isPartialTag(String text, int start) {
        int length = text.length() - start;
        return TAGS.stream().anyMatch(tag -> length < tag.length()
                && text.regionMatches(true, start, tag, 0, length));
    }
}
