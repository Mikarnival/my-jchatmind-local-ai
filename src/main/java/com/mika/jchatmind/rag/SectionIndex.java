package com.mika.jchatmind.rag;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** Recognizes this corpus's level-two headings, not a general Markdown parser. */
final class SectionIndex {
    private static final Pattern HEADING = Pattern.compile(
            "(?m)^## ([A-Z]{2}-[0-9]{2}) — [^\\r\\n]+(?:\\r?\\n|$)");

    record Section(String id, int start, int end) {}

    static List<Section> sections(String content) {
        var matcher = HEADING.matcher(content);
        List<String> ids = new ArrayList<>();
        List<Integer> starts = new ArrayList<>();
        while (matcher.find()) {
            ids.add(matcher.group(1));
            starts.add(matcher.start());
        }
        List<Section> result = new ArrayList<>();
        for (int i = 0; i < starts.size(); i++) {
            result.add(new Section(ids.get(i), starts.get(i),
                    i + 1 < starts.size() ? starts.get(i + 1) : content.length()));
        }
        return result;
    }

    static Chunk slice(Document document, String configuration, int start, int end,
                       List<Section> sections) {
        List<String> ids = sections.stream()
                .filter(section -> start < section.end() && end > section.start())
                .map(Section::id).distinct().toList();
        return new Chunk(document.id() + ":" + configuration + ":" + start + "-" + end,
                document.id(), document.content().substring(start, end), document.source(),
                start, end, ids);
    }
}
