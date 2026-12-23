package local.gwl;

import com.fasterxml.jackson.core.*;
import com.fasterxml.jackson.databind.*;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.regex.Pattern;

final class Story {
    static final int LIMIT = 1048576;
    private static final ObjectMapper JSON = new ObjectMapper(JsonFactory.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .streamReadConstraints(StreamReadConstraints.builder().maxNestingDepth(16).build()).build())
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    private static final Pattern UNSAFE = Pattern.compile(
            "[<>\\p{C}]|(?:data|javascript|https?|file)\\s*:|[a-z0-9+/]{100}",Pattern.CASE_INSENSITIVE);

    static void check(boolean valid, String message) {
        if (!valid) throw new IllegalArgumentException(message);
    }

    static JsonNode decode(String text) {
        try {
            return JSON.readTree(text);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("请检查 JSON 格式、重复字段或嵌套深度");
        }
    }

    static void fields(JsonNode node, String... keys) {
        check(node.isObject() && node.size()==keys.length, "字段数量不符合要求");
        for (String key : keys) check(node.has(key), "缺少字段 "+key);
    }

    static String clean(JsonNode node, int max) {
        String text = node.textValue();
        check(text!=null && !text.isBlank() && text.codePointCount(0,text.length())<=max,
                "文字为空或过长，上限 "+max+" 字");
        check(!UNSAFE.matcher(text).find(), "禁止控制字符、标记、链接或编码素材");
        return text;
    }

    static JsonNode parse(String raw) {
        check(raw.getBytes(StandardCharsets.UTF_8).length<=LIMIT && StandardCharsets.UTF_8.newEncoder().canEncode(raw),
                "文件应为不超过 1 MiB 的 UTF-8 文本");
        JsonNode s = decode(raw);
        check("story".equals(s.path("kind").textValue()), "仅接收 story，私人 save 禁止分享");
        fields(s,"format","version","kind","title","mode","source","turns","cursor");
        check("gwl".equals(s.get("format").textValue()) && s.get("version").isInt()
                && s.get("version").intValue()==1 && Set.of("side","after").contains(s.get("mode").asText()), "不符合 GWL v1");
        clean(s.get("title"),80);
        JsonNode source=s.get("source"), turns=s.get("turns"), cursor=s.get("cursor");
        fields(source,"scene","summary");
        clean(source.get("scene"),160);
        clean(source.get("summary"),500);
        check(turns.isArray() && turns.size()>0 && turns.size()<=2000,"需 1–2000 条对白");
        for (JsonNode t : turns) {
            fields(t,"speaker","text");
            clean(t.get("speaker"),40);
            clean(t.get("text"),2000);
        }
        check(cursor.isInt() && cursor.intValue()>=0 && cursor.intValue()<turns.size(),"cursor 超出对白范围");
        return s;
    }
}
