
# Action helpers

> GitHub Actions helpers for the Quarkus project

This repository contains a GitHub Action powered by [Quarkus GitHub Action](https://github.com/quarkiverse/quarkus-github-action).

When pushing to the `main` branch, the GitHub Action artifact is automatically published to the Maven repository of this GitHub repository.

The `action.yml` descriptor instructs GitHub Actions to run this published artifact using JBang when the action is executed.

## Available actions

Each helper is selected with the `action` input.

### `jacoco-report`

Publishes a JaCoCo coverage summary as a pull request comment and/or a job summary.

```yaml
- name: Add Coverage Comment
  uses: quarkusio/action-helpers@main
  if: always()
  with:
    action: jacoco-report
    github-token: ${{ secrets.GITHUB_TOKEN }}
    paths: |
      ${{ github.workspace }}/**/target/jacoco-report/jacoco.xml
    min-coverage-overall: 40
    min-coverage-changed-files: 40
    title: "📊 Coverage Report"
    update-comment: true
```

The job needs `pull-requests: write` to be able to comment.

| Input | Default | Description |
|---|---|---|
| `paths` | *(required)* | Comma separated paths to the JaCoCo XML reports. Supports glob patterns. |
| `min-coverage-overall` | `80` | Threshold for the overall project. |
| `min-coverage-changed-files` | `80` | Threshold for the files changed in the pull request. |
| `title` | | Title of the comment. Rendered as a `###` heading unless it already starts with `#`. |
| `update-comment` | `false` | Update the existing comment instead of adding a new one. Requires `title`. |
| `comment-type` | `pr_comment` | `pr_comment`, `summary`, or `both`. |
| `pr-number` | | Pull request to comment on. Inferred from the event when not set. |
| `skip-if-no-changes` | `false` | Skip the comment entirely when no changed file has coverage. |
| `pass-emoji` | `:green_apple:` | Status emoji when coverage meets the threshold. |
| `fail-emoji` | `:x:` | Status emoji when coverage is below the threshold. |
| `continue-on-error` | `true` | Log errors instead of failing the step. |
| `debug-mode` | `false` | Print additional diagnostics. |

| Output | Description |
|---|---|
| `coverage-overall` | Overall coverage of the project. |
| `coverage-changed-files` | Coverage of the files changed in the pull request. |

> **The thresholds only select the status emoji — they never fail the build.** This matches
> [`madrapps/jacoco-report`](https://github.com/madrapps/jacoco-report), which this is a port of.
> Use the `coverage-overall` / `coverage-changed-files` outputs if you want to gate on coverage.

Coverage is computed from the `INSTRUCTION` counter, and a JaCoCo source file is matched to a
changed file when the changed path ends with `<package>/<sourcefile>`.
