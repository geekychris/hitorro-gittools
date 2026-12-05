package com.hitorro.gittools.git;

import com.hitorro.gittools.model.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Git Service")
class GitServiceTest {

    @TempDir
    Path tmp;

    private Path repo;
    private Path remote;
    private final GitService gitService = new GitService();
    private String firstHash;

    /** Builds: 3 commits on main (a.txt, b.txt, a.txt edited), branch feature, tag v1.0 (annotated), v0.9 (lightweight), origin remote. */
    @BeforeEach
    void setUp() throws Exception {
        repo = Files.createDirectory(tmp.resolve("repo"));
        remote = tmp.resolve("remote.git");
        git(repo, "init", "-q", "-b", "main");
        git(repo, "config", "user.name", "Test User");
        git(repo, "config", "user.email", "test@example.com");
        git(repo, "config", "commit.gpgsign", "false");
        git(repo, "config", "tag.gpgsign", "false");

        Files.writeString(repo.resolve("a.txt"), "one\n");
        git(repo, "add", "a.txt");
        git(repo, "commit", "-q", "-m", "first commit");
        firstHash = git(repo, "rev-parse", "HEAD");
        git(repo, "tag", "v0.9");

        Files.writeString(repo.resolve("b.txt"), "two\n");
        git(repo, "add", "b.txt");
        git(repo, "commit", "-q", "-m", "second commit");

        Files.writeString(repo.resolve("a.txt"), "one\nthree\n");
        git(repo, "add", "a.txt");
        git(repo, "commit", "-q", "-m", "third commit");

        git(repo, "branch", "feature");
        git(repo, "tag", "-a", "v1.0", "-m", "release one");
        git(repo, "remote", "add", "origin", remote.toString());
    }

    private static String git(Path dir, String... args) throws IOException, InterruptedException {
        var cmd = new java.util.ArrayList<String>();
        cmd.add("git");
        cmd.addAll(List.of(args));
        var pb = new ProcessBuilder(cmd).directory(dir.toFile()).redirectErrorStream(true);
        pb.environment().put("GIT_CONFIG_GLOBAL", "/dev/null");
        pb.environment().put("GIT_CONFIG_SYSTEM", "/dev/null");
        Process p = pb.start();
        String out = new String(p.getInputStream().readAllBytes());
        if (p.waitFor() != 0) throw new IllegalStateException("git " + List.of(args) + " failed: " + out);
        return out.trim();
    }

    @Test
    void shouldDetectGitRepository() throws Exception {
        assertThat(gitService.isGitRepository(repo)).isTrue();
        Path empty = Files.createDirectory(tmp.resolve("empty"));
        assertThat(gitService.isGitRepository(empty)).isFalse();
    }

    @Test
    void shouldGetCurrentBranch() throws Exception {
        assertThat(gitService.getCurrentBranch(repo)).isEqualTo("main");
        git(repo, "checkout", "-q", "feature");
        assertThat(gitService.getCurrentBranch(repo)).isEqualTo("feature");
    }

    @Test
    void shouldGetHeadCommit() throws Exception {
        String hash = gitService.getHeadCommitHash(repo);
        assertThat(hash).hasSize(40).isEqualTo(git(repo, "rev-parse", "HEAD"));
    }

    @Test
    void shouldListBranches() {
        List<GitBranch> branches = gitService.listBranches(repo);
        assertThat(branches).extracting(GitBranch::name).containsExactlyInAnyOrder("main", "feature");
        assertThat(branches).allSatisfy(b -> {
            assertThat(b.lastCommitHash()).isNotBlank();
            assertThat(b.isRemote()).isFalse();
        });
    }

    @Test
    void shouldListTags() throws Exception {
        List<GitTag> tags = gitService.listTags(repo);
        assertThat(tags).extracting(GitTag::name).containsExactlyInAnyOrder("v0.9", "v1.0");
        GitTag annotated = tags.stream().filter(t -> t.name().equals("v1.0")).findFirst().orElseThrow();
        assertThat(annotated.message()).isEqualTo("release one");
        assertThat(annotated.commitHash()).isNotBlank();
        // lightweight tag points straight at the first commit; its subject is the commit subject
        GitTag light = tags.stream().filter(t -> t.name().equals("v0.9")).findFirst().orElseThrow();
        assertThat(firstHash).startsWith(light.commitHash());
        assertThat(light.message()).isEqualTo("first commit");
    }

    @Test
    void shouldGetLog() {
        List<GitCommit> commits = gitService.log(repo, 10, null);
        assertThat(commits).extracting(GitCommit::message)
                .containsExactly("third commit", "second commit", "first commit");
        assertThat(commits).allSatisfy(c -> {
            assertThat(c.hash()).hasSize(40);
            assertThat(c.author()).isEqualTo("Test User");
            assertThat(c.authorEmail()).isEqualTo("test@example.com");
        });
        assertThat(commits.get(2).hash()).isEqualTo(firstHash);
        assertThat(gitService.log(repo, 2, null)).hasSize(2);
        assertThat(gitService.log(repo, 10, "feature")).hasSize(3);
    }

    @Test
    void shouldGetCommitByHash() {
        GitCommit head = gitService.log(repo, 1, null).get(0);
        GitCommit commit = gitService.getCommit(repo, head.hash());
        assertThat(commit).isNotNull();
        assertThat(commit.hash()).isEqualTo(head.hash());
        assertThat(commit.message()).isEqualTo("third commit");
        assertThat(gitService.getCommit(repo, "0".repeat(40))).isNull();
    }

    @Test
    void shouldGetChangedFiles() {
        String head = gitService.getHeadCommitHash(repo);
        assertThat(gitService.getChangedFiles(repo, head)).containsExactly("a.txt");
        String second = gitService.log(repo, 3, null).get(1).hash();
        assertThat(gitService.getChangedFiles(repo, second)).containsExactly("b.txt");
        // diff-tree without --root reports nothing for the root commit (current behaviour)
        assertThat(gitService.getChangedFiles(repo, firstHash)).isEmpty();
    }

    @Test
    void shouldGetRemoteUrl() {
        assertThat(gitService.getRemoteUrl(repo, "origin")).isEqualTo(remote.toString());
        assertThat(gitService.getRemoteUrl(repo, "nonexistent")).isNull();
    }

    @Test
    void shouldGetRepoStats() {
        var stats = gitService.getRepoStats(repo);
        assertThat(stats).containsEntry("commitCount", 3).containsEntry("contributorCount", 1);
    }
}
