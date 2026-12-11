package io.quarkus.bot.jacoco;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Extracts the line numbers added by a pull request from a unified diff patch.
 * <p>
 * Port of {@code getChangedLines} and its helper {@code getDiffGroups} from {@code src/util.ts} in
 * madrapps/jacoco-report v1.8.0. The walk is deliberately literal: the counter is incremented for
 * every line of a hunk and decremented again for deletions, so the recorded numbers are positions
 * in the <em>new</em> file.
 */
public final class DiffParser {

    /**
     * Hunk header pattern, verbatim from the original. The second group is the first line number of
     * the hunk in the new file.
     */
    private static final Pattern HUNK_HEADER = Pattern.compile("^@@ -([0-9]*),?\\S* \\+([0-9]*),?");

    private DiffParser() {
    }

    /**
     * Returns the line numbers added by the patch, de-duplicated but in the order in which they
     * appear in the patch (the original builds a {@code Set} and spreads it, which preserves
     * insertion order).
     *
     * @param patch the unified diff of a single file, as returned by the GitHub API; may be
     *        {@code null} or blank, in which case an empty list is returned
     */
    public static List<Integer> getChangedLines(String patch) {
        Set<Integer> lineNumbers = new LinkedHashSet<>();
        if (patch != null && !patch.isBlank()) {
            // -1 so that trailing empty lines survive the split, as they do in JavaScript.
            String[] lines = patch.split("\n", -1);
            for (List<String> group : getDiffGroups(lines)) {
                String firstLine = group.get(0);
                Matcher matcher = HUNK_HEADER.matcher(firstLine);
                if (matcher.find()) {
                    String start = matcher.group(2);
                    if (start.isEmpty()) {
                        // parseInt('') is NaN in the original, which can never match a line number.
                        continue;
                    }
                    int bX = Integer.parseInt(start);
                    for (int i = 1; i < group.size(); i++) {
                        String line = group.get(i);
                        bX++;
                        if (line.startsWith("+")) {
                            lineNumbers.add(bX - 1);
                        } else if (line.startsWith("-")) {
                            bX--;
                        }
                    }
                }
            }
        }
        return new ArrayList<>(lineNumbers);
    }

    /**
     * Splits the patch into hunks. A new group starts at every line beginning with {@code @@}, and
     * that header line is the first element of the group. Anything before the first header (the
     * {@code diff --git}/{@code ---}/{@code +++} preamble) is discarded, exactly as in the original.
     */
    private static List<List<String>> getDiffGroups(String[] lines) {
        List<List<String>> groups = new ArrayList<>();
        List<String> group = null;
        for (String line : lines) {
            if (line.startsWith("@@")) {
                group = new ArrayList<>();
                groups.add(group);
            }
            if (group != null) {
                group.add(line);
            }
        }
        return groups;
    }
}
