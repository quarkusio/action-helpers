package io.quarkus.bot.jacoco;

import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.Set;
import java.util.stream.Stream;

import jakarta.inject.Inject;

import org.kohsuke.github.GHCommit;
import org.kohsuke.github.GHCompare;
import org.kohsuke.github.GHPullRequest;
import org.kohsuke.github.GHRepository;
import org.kohsuke.github.GitHub;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.MissingNode;

import io.quarkiverse.githubaction.Action;
import io.quarkiverse.githubaction.Commands;
import io.quarkiverse.githubaction.Context;
import io.quarkiverse.githubaction.Inputs;
import io.quarkus.bot.common.PullRequestComments;

/**
 * Publishes a JaCoCo coverage summary as a pull request comment and/or a job summary.
 * <p>
 * This is a port of <a href="https://github.com/madrapps/jacoco-report">madrapps/jacoco-report</a>
 * v1.8.0 ({@code src/action.ts}). Input names are kept identical so migrating a workflow is a
 * one-line change.
 * <p>
 * Note that, as in the original, {@code min-coverage-overall} and {@code min-coverage-changed-files}
 * only select the pass/fail emoji shown in the table. They never fail the build.
 */
public class JacocoReportAction {

    private static final String DEFAULT_MIN_COVERAGE = "80";
    private static final String DEFAULT_PASS_EMOJI = ":green_apple:";
    private static final String DEFAULT_FAIL_EMOJI = ":x:";
    private static final String COMMENT_TYPE_PR = "pr_comment";
    private static final String COMMENT_TYPE_SUMMARY = "summary";
    private static final String COMMENT_TYPE_BOTH = "both";
    private static final Set<String> VALID_COMMENT_TYPES = Set.of(COMMENT_TYPE_PR, COMMENT_TYPE_SUMMARY, COMMENT_TYPE_BOTH);

    @Inject
    ObjectMapper objectMapper;

    @Action("jacoco-report")
    void jacocoReport(Context context, Commands commands, Inputs inputs, GitHub gitHub) {
        boolean continueOnError = inputs.getBoolean("continue-on-error").orElse(true);

        try {
            run(context, commands, inputs, gitHub);
        } catch (Exception e) {
            if (continueOnError) {
                commands.error("jacoco-report failed: " + e.getMessage());
            } else {
                throw new IllegalStateException("jacoco-report failed: " + e.getMessage(), e);
            }
        }
    }

    private void run(Context context, Commands commands, Inputs inputs, GitHub gitHub) throws IOException {
        String pathsInput = inputs.getRequired("paths");
        double minCoverageOverall = Double.parseDouble(inputs.get("min-coverage-overall").orElse(DEFAULT_MIN_COVERAGE));
        double minCoverageChangedFiles = Double
                .parseDouble(inputs.get("min-coverage-changed-files").orElse(DEFAULT_MIN_COVERAGE));
        String title = inputs.get("title").orElse("");
        boolean updateComment = inputs.getBoolean("update-comment").orElse(false);
        boolean skipIfNoChanges = inputs.getBoolean("skip-if-no-changes").orElse(false);
        String passEmoji = inputs.get("pass-emoji").orElse(DEFAULT_PASS_EMOJI);
        String failEmoji = inputs.get("fail-emoji").orElse(DEFAULT_FAIL_EMOJI);
        boolean debugMode = inputs.getBoolean("debug-mode").orElse(false);
        String commentType = inputs.get("comment-type").orElse(COMMENT_TYPE_PR);

        if (!VALID_COMMENT_TYPES.contains(commentType)) {
            throw new IllegalArgumentException("'comment-type' " + commentType + " is invalid");
        }
        if (updateComment && title.isBlank()) {
            commands.notice("'title' is not set. 'update-comment' does not work without 'title'");
        }

        String event = context.getGitHubEventName();
        commands.notice("Event is " + event);

        GHRepository repository = gitHub.getRepository(context.getGitHubRepository());
        JsonNode payload = readEventPayload(context, commands, debugMode);

        ComparisonTarget target = resolveComparison(event, context, payload, repository, inputs, commands, debugMode);

        commands.notice("base sha: " + target.base());
        commands.notice("head sha: " + target.head());

        List<JacocoModel.ChangedFile> changedFiles = getChangedFiles(repository, target, commands, debugMode);

        List<Path> reportFiles = resolveReportPaths(context, pathsInput, commands, debugMode);
        List<JacocoModel.Report> reports = new ArrayList<>();
        for (Path reportFile : reportFiles) {
            reports.add(JacocoXmlParser.parse(reportFile));
        }

        CoverageModel.ProjectCoverage project = CoverageProcessor.getProjectCoverage(reports, changedFiles);

        commands.setOutput("coverage-overall",
                Percentages.stripTrailingZeros(project.overall() != null ? project.overall().percentage() : 100));
        commands.setOutput("coverage-changed-files", Percentages.stripTrailingZeros(project.coverageChangedFiles()));

        if (skipIfNoChanges && project.modules().isEmpty()) {
            if (debugMode) {
                commands.notice("skip: true");
            }
            return;
        }

        String body = CommentRenderer.getPRComment(project,
                new CoverageModel.MinCoverage(minCoverageOverall, minCoverageChangedFiles),
                title,
                new CoverageModel.Emoji(passEmoji, failEmoji));

        if (COMMENT_TYPE_PR.equals(commentType) || COMMENT_TYPE_BOTH.equals(commentType)) {
            addComment(repository, target.prNumber(), updateComment, CommentRenderer.getTitle(title), body, commands,
                    debugMode);
        }
        if (COMMENT_TYPE_SUMMARY.equals(commentType) || COMMENT_TYPE_BOTH.equals(commentType)) {
            commands.appendJobSummary(body);
        }
    }

    /** The commit range to diff, plus the pull request to comment on. */
    record ComparisonTarget(String base, String head, OptionalInt prNumber) {
    }

    /**
     * Mirrors the event switch in {@code action.ts}: which commits to compare, and which pull
     * request to comment on, depends on how the workflow was triggered.
     */
    private ComparisonTarget resolveComparison(String event, Context context, JsonNode payload, GHRepository repository,
            Inputs inputs, Commands commands, boolean debugMode) throws IOException {
        String sha = context.getGitHubSha();
        String base = sha;
        String head = sha;

        OptionalInt prNumber = inputs.getInt("pr-number");

        switch (event == null ? "" : event) {
            case "pull_request", "pull_request_target" -> {
                base = text(payload.path("pull_request").path("base").path("sha"), base);
                head = text(payload.path("pull_request").path("head").path("sha"), head);
                if (prNumber.isEmpty()) {
                    prNumber = intValue(payload.path("pull_request").path("number"));
                }
            }
            case "push" -> {
                base = text(payload.path("before"), base);
                head = text(payload.path("after"), head);
                if (prNumber.isEmpty()) {
                    prNumber = pullRequestAssociatedWithCommit(repository, sha, commands, debugMode);
                }
            }
            case "workflow_dispatch", "schedule" -> {
                if (prNumber.isEmpty()) {
                    prNumber = pullRequestAssociatedWithCommit(repository, sha, commands, debugMode);
                }
            }
            case "workflow_run" -> {
                JsonNode pullRequests = payload.path("workflow_run").path("pull_requests");
                if (pullRequests.isArray() && !pullRequests.isEmpty()) {
                    JsonNode first = pullRequests.get(0);
                    base = text(first.path("base").path("sha"), base);
                    head = text(first.path("head").path("sha"), head);
                    if (prNumber.isEmpty()) {
                        prNumber = intValue(first.path("number"));
                    }
                } else if (prNumber.isEmpty()) {
                    prNumber = pullRequestAssociatedWithCommit(repository, sha, commands, debugMode);
                }
            }
            default -> throw new IllegalArgumentException("The event " + event + " is not supported.");
        }

        return new ComparisonTarget(base, head, prNumber);
    }

    private static String text(JsonNode node, String fallback) {
        return node != null && node.isTextual() && !node.asText().isBlank() ? node.asText() : fallback;
    }

    private static OptionalInt intValue(JsonNode node) {
        return node != null && node.isInt() ? OptionalInt.of(node.asInt()) : OptionalInt.empty();
    }

    private JsonNode readEventPayload(Context context, Commands commands, boolean debugMode) {
        String eventPath = context.getGitHubEventPath();
        if (eventPath == null || eventPath.isBlank() || !Files.isReadable(Path.of(eventPath))) {
            return MissingNode.getInstance();
        }
        try {
            return objectMapper.readTree(Path.of(eventPath).toFile());
        } catch (IOException e) {
            if (debugMode) {
                commands.notice("Unable to read the event payload: " + e.getMessage());
            }
            return MissingNode.getInstance();
        }
    }

    private static OptionalInt pullRequestAssociatedWithCommit(GHRepository repository, String sha, Commands commands,
            boolean debugMode) {
        if (sha == null || sha.isBlank()) {
            return OptionalInt.empty();
        }
        try {
            List<GHPullRequest> associated = repository.getCommit(sha).listPullRequests().toList();
            return associated.isEmpty() ? OptionalInt.empty() : OptionalInt.of(associated.get(0).getNumber());
        } catch (IOException e) {
            if (debugMode) {
                commands.notice("Unable to find a pull request associated with " + sha + ": " + e.getMessage());
            }
            return OptionalInt.empty();
        }
    }

    private static List<JacocoModel.ChangedFile> getChangedFiles(GHRepository repository, ComparisonTarget target,
            Commands commands, boolean debugMode) throws IOException {
        List<JacocoModel.ChangedFile> changedFiles = new ArrayList<>();
        GHCompare compare = repository.getCompare(target.base(), target.head());
        GHCommit.File[] files = compare.getFiles();
        if (files == null) {
            return changedFiles;
        }
        for (GHCommit.File file : files) {
            // getBlobUrl() is a URL on GHCommit.File; Objects.toString keeps this null-safe
            // without pinning the call site to a particular return type.
            JacocoModel.ChangedFile changedFile = new JacocoModel.ChangedFile(file.getFileName(),
                    Objects.toString(file.getBlobUrl(), null),
                    DiffParser.getChangedLines(file.getPatch()));
            if (debugMode) {
                commands.notice("file: " + changedFile.filePath() + " lines: " + changedFile.lines());
            }
            changedFiles.add(changedFile);
        }
        return changedFiles;
    }

    /**
     * Resolves the comma separated, possibly globbed, {@code paths} input into actual files.
     * <p>
     * Walking starts at the longest literal prefix of each pattern so that a pattern anchored in
     * the workspace does not force a walk of the whole filesystem.
     */
    private static List<Path> resolveReportPaths(Context context, String pathsInput, Commands commands, boolean debugMode)
            throws IOException {
        Set<Path> resolved = new LinkedHashSet<>();
        String workspaceValue = context.getGitHubWorkspace();
        Path workspace = Paths.get(workspaceValue != null && !workspaceValue.isBlank() ? workspaceValue : ".")
                .toAbsolutePath().normalize();

        for (String rawPattern : pathsInput.split("[,\\n]")) {
            String pattern = rawPattern.trim();
            if (pattern.isEmpty()) {
                continue;
            }
            Path patternPath = Paths.get(pattern).isAbsolute() ? Paths.get(pattern) : workspace.resolve(pattern);
            String normalizedPattern = patternPath.toString();
            PathMatcher matcher = FileSystems.getDefault().getPathMatcher("glob:" + normalizedPattern);

            Path walkRoot = literalPrefix(normalizedPattern);
            if (!Files.isDirectory(walkRoot)) {
                if (debugMode) {
                    commands.notice("Skipping pattern with no existing root: " + normalizedPattern);
                }
                continue;
            }
            try (Stream<Path> walk = Files.walk(walkRoot)) {
                walk.filter(Files::isRegularFile)
                        .filter(matcher::matches)
                        .sorted(Comparator.comparing(Path::toString))
                        .forEach(resolved::add);
            }
        }

        if (debugMode) {
            commands.notice("Resolved files: " + resolved);
        }
        if (resolved.isEmpty()) {
            commands.warning("No JaCoCo report matched " + pathsInput);
        }
        return List.copyOf(resolved);
    }

    /** Longest directory prefix of a glob pattern that contains no wildcard character. */
    static Path literalPrefix(String pattern) {
        int wildcard = indexOfFirstWildcard(pattern);
        String literal = wildcard < 0 ? pattern : pattern.substring(0, wildcard);
        int lastSeparator = literal.lastIndexOf(FileSystems.getDefault().getSeparator());
        if (lastSeparator <= 0) {
            return Paths.get(FileSystems.getDefault().getSeparator());
        }
        return Paths.get(literal.substring(0, lastSeparator));
    }

    private static int indexOfFirstWildcard(String pattern) {
        int best = -1;
        for (char c : new char[] { '*', '?', '[', '{' }) {
            int index = pattern.indexOf(c);
            if (index >= 0 && (best < 0 || index < best)) {
                best = index;
            }
        }
        return best;
    }

    private static void addComment(GHRepository repository, OptionalInt prNumber, boolean update, String formattedTitle,
            String body, Commands commands, boolean debugMode) throws IOException {
        if (prNumber.isEmpty()) {
            if (debugMode) {
                commands.notice("prNumber not present");
            }
            return;
        }

        GHPullRequest pullRequest = repository.getPullRequest(prNumber.getAsInt());

        if (update && !formattedTitle.isEmpty()) {
            // The original matches on the rendered title rather than on a hidden marker, so that a
            // comment written by a previous run of madrapps/jacoco-report is still recognised.
            boolean updated = PullRequestComments.createOrUpdate(pullRequest, body,
                    PullRequestComments.startingWith(formattedTitle));
            if (debugMode) {
                commands.notice(updated ? "Updated the existing comment" : "Created a new comment");
            }
            return;
        }

        if (debugMode) {
            commands.notice("Creating a new comment");
        }
        pullRequest.comment(body);
    }
}
