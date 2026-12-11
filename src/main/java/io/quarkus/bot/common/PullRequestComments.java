package io.quarkus.bot.common;

import java.io.IOException;
import java.util.Optional;
import java.util.function.Predicate;

import org.kohsuke.github.GHIssueComment;
import org.kohsuke.github.GHPullRequest;

/**
 * Helpers for the "one comment, kept up to date" pattern shared by several actions.
 */
public final class PullRequestComments {

    private PullRequestComments() {
    }

    /**
     * Updates the first comment matching {@code isMaintained}, or adds a new one when none matches.
     * <p>
     * How a maintained comment is recognised is left to the caller, because the actions disagree:
     * {@code maintain-one-comment} looks for an invisible marker anywhere in the body, while
     * {@code jacoco-report} looks for a body starting with its configured title, which is what the
     * action it was ported from did.
     *
     * @param pullRequest the pull request to comment on
     * @param body the full body to write
     * @param isMaintained identifies a previously written comment to update
     * @return {@code true} if an existing comment was updated, {@code false} if one was created
     */
    public static boolean createOrUpdate(GHPullRequest pullRequest, String body,
            Predicate<GHIssueComment> isMaintained) throws IOException {
        Optional<GHIssueComment> maintainedComment = pullRequest.listComments().toList().stream()
                .filter(isMaintained)
                .findFirst();

        if (maintainedComment.isEmpty()) {
            pullRequest.comment(body);
            return false;
        }

        maintainedComment.get().update(body);
        return true;
    }

    /** Matches a comment containing {@code marker} anywhere in its body. */
    public static Predicate<GHIssueComment> containingMarker(String marker) {
        return comment -> comment.getBody() != null && comment.getBody().contains(marker);
    }

    /** Matches a comment whose body starts with {@code prefix}. */
    public static Predicate<GHIssueComment> startingWith(String prefix) {
        return comment -> comment.getBody() != null && comment.getBody().startsWith(prefix);
    }
}
