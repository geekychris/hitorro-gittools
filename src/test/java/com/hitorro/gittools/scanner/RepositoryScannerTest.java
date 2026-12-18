package com.hitorro.gittools.scanner;

import com.hitorro.gittools.git.GitService;
import com.hitorro.gittools.model.GitRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Repository Scanner")
class RepositoryScannerTest {

    private final RepositoryScanner scanner = new RepositoryScanner(new GitService());

    @TempDir
    Path tmp;

    private Path createRepo(Path parent, String name) throws Exception {
        Path dir = Files.createDirectories(parent.resolve(name));
        git(dir, "init", "-b", "main");
        git(dir, "-c", "user.name=t", "-c", "user.email=t@t", "commit", "--allow-empty", "-m", "init");
        return dir;
    }

    private void git(Path dir, String... args) throws Exception {
        String[] cmd = new String[args.length + 1];
        cmd[0] = "git";
        System.arraycopy(args, 0, cmd, 1, args.length);
        Process p = new ProcessBuilder(cmd).directory(dir.toFile()).redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes());
        assertThat(p.waitFor()).as("git %s: %s", String.join(" ", args), out).isZero();
    }

    @Test
    void shouldFindGitRepositories() throws Exception {
        Path a = createRepo(tmp, "hitorro-sample-a");
        Path b = createRepo(tmp, "hitorro-sample-b");
        Files.createDirectories(tmp.resolve("plain-dir"));

        List<GitRepository> repos = scanner.scan(tmp);

        assertThat(repos).extracting(GitRepository::name)
                .containsExactly("hitorro-sample-a", "hitorro-sample-b");
        assertThat(repos).extracting(GitRepository::path).containsExactly(a, b);
    }

    @Test
    void shouldPopulateRepoInfo() throws Exception {
        Path repo = createRepo(tmp, "hitorro-sample");

        List<GitRepository> repos = scanner.scan(tmp);

        assertThat(repos).hasSize(1);
        GitRepository r = repos.get(0);
        assertThat(r.name()).isNotBlank().isEqualTo("hitorro-sample");
        assertThat(r.path()).isEqualTo(repo);
        assertThat(r.currentBranch()).isEqualTo("main");
        assertThat(r.branchCount()).isGreaterThanOrEqualTo(1);
        assertThat(r.lastCommitMessage()).isEqualTo("init");
    }

    @Test
    void shouldSkipExcludedDirs() throws Exception {
        Path target = Files.createDirectories(tmp.resolve("target"));
        createRepo(target, "hitorro-hidden");
        createRepo(tmp, "hitorro-visible");

        List<GitRepository> repos = scanner.scan(tmp);

        assertThat(repos).extracting(GitRepository::name).containsExactly("hitorro-visible");
    }

    @Test
    void shouldHandleNonExistentPath() {
        List<GitRepository> repos = scanner.scan(tmp.resolve("missing"));
        assertThat(repos).isEmpty();
    }
}
