using System.ComponentModel;
using System.Diagnostics;
using System.Text;
using System.Text.Json;

namespace SmcTerminal.Gateway.Services;

/// <summary>Where the GOD'S EYE tab keeps God's Eye View (Bilawal Sidhu, MIT) and where its server answers.</summary>
public sealed record GodsEyeOptions(string Root, string LogFile, Uri Archive, string? Node, int Port)
{
    public string AppDirectory => Path.Combine(Root, "app");
    public string ManifestFile => Path.Combine(Root, "installed.json");
    public string SettingsFile => Path.Combine(Root, "sharx-settings.json");
    public string StagingDirectory => Path.Combine(Root, "app.new");
}

/// <summary>What the last install put on disk (installed.json). <c>Files</c> are the archive's files, relative to the app folder.</summary>
public sealed record GodsEyeInstall(string? Commit, string? Version, DateTimeOffset InstalledAt, string Node, string NodeVersion, string Archive,
    bool SetupOk, IReadOnlyList<string> Files);

public sealed record GodsEyeInstallView(string? Commit, string? Version, DateTimeOffset InstalledAt, string NodeVersion, bool SetupOk);

/// <summary>The install job: State running | done | failed | canceled; Step node | download | extract | deps | doctor.</summary>
public sealed record GodsEyeJobState(string State, string Step, DateTimeOffset Started, DateTimeOffset? Finished, string? Error);

/// <summary>God's Eye View started by this app: State stopped | running | stopping | exited; <c>Lan</c>: shared on the local network.</summary>
public sealed record GodsEyeProcessState(string State, int? Pid, DateTimeOffset? Started, int? ExitCode, DateTimeOffset? Exited, bool Lan);

/// <summary>Node.js on this PC, judged like God's Eye View's own setup doctor: Level ok | warn | error (too old) | missing.
/// <c>Advisory</c>: a supported version without the security fixes God's Eye View recommends.</summary>
public sealed record GodsEyeNodeState(string Level, string? Version, string? Path, string Summary, string? Advisory);

/// <summary>The server on this PC: State online (God's Eye View answers) | offline | other (the port answers, but not with
/// God's Eye View). <c>LanUrl</c>: its address for the phone while it is shared on the local network.</summary>
public sealed record GodsEyeServerState(string State, string? Url, string? LanUrl, string? Detail, DateTimeOffset Checked);

/// <summary>Everything the GOD'S EYE tab shows. <c>Log</c> holds the output lines after the caller's <c>after</c> sequence
/// number (at most 150); <c>LogSeq</c> is the number of the last line.</summary>
public sealed record GodsEyeStatus(
    string Mode, string Source, string License, string LicenseUrl, string Notice, string Folder, int Port, bool Installed,
    GodsEyeInstallView? Install, GodsEyeNodeState Node, GodsEyeJobState? Job, GodsEyeProcessState Process, GodsEyeServerState Server,
    bool Lan, long LogSeq, IReadOnlyList<string> Log);

public sealed record GodsEyeResult(bool Ok, string? Error, string Message);

/// <summary>The tab's own choices (sharx-settings.json): whether God's Eye View is shared on the local network.</summary>
public sealed record GodsEyeSettings(bool Lan);

/// <summary>
/// Installs God's Eye View for the GOD'S EYE tab and runs it unmodified, the way its README describes: the official
/// repository archive, <c>npm ci</c>, <c>npm run doctor</c>, then <c>npm run dev</c> on this PC (loopback only unless
/// the user shares it on the local network). God's Eye View stays a separate program: its code is downloaded from its
/// repository and is not part of SHARX; it keeps its own keys (.env, saved from its POWER UP panel), caches and logs in
/// its folder. Node.js is not installed by SHARX. The server started here is owned by the gateway: it is placed in the
/// same kill-on-close job as the engine and is closed when the app closes.
/// </summary>
public sealed class GodsEyeService(GodsEyeOptions options, IHttpClientFactory http, ILogger<GodsEyeService> log) : IHostedService, IDisposable
{
    public const string HttpName = "godseye";
    public const string Source = "https://github.com/bilawalsidhu/gods-eye-view";
    public const string License = "MIT";
    public const string LicenseUrl = Source + "/blob/main/LICENSE";
    public const string Notice = "God's Eye View™ is a trademark of Metaversity LLC, used under license by Halfpixel, Inc. " +
        "God's Eye View © 2026 Bilawal Sidhu, MIT License.";
    public const string NodeDownload = "https://nodejs.org/";

    // the archive is ~60 MB (source, bundled datasets, 3D models); node_modules come from npm ci
    private static readonly ArchiveLimits Limits = new(400L << 20, 1200L << 20, 40_000);
    private static readonly string[] Required = { "package.json", "package-lock.json", "index.html", "server/standalone/vite.config.js", "LICENSE" };
    private const int ShownLines = 150;

    private readonly object _gate = new();
    private readonly OutputLog _output = new();
    private readonly JsonFile<GodsEyeInstall> _manifest = new(options.ManifestFile, log);
    private readonly CancellationTokenSource _stopping = new();
    private readonly SemaphoreSlim _probeLock = new(1, 1);
    private readonly SemaphoreSlim _nodeLock = new(1, 1);
    private readonly HttpClient _probe = new(new SocketsHttpHandler
    {
        AllowAutoRedirect = false, UseProxy = false, ConnectTimeout = TimeSpan.FromSeconds(1.5),
    }) { Timeout = TimeSpan.FromSeconds(5) };
    private GodsEyeJobState? _job;
    private CancellationTokenSource? _jobCts;
    private Task _jobTask = Task.CompletedTask;
    private Process? _process;
    private GodsEyeProcessState _processState = new("stopped", null, null, null, null, false);
    private GodsEyeServerState? _server;
    private (DateTimeOffset At, NodeInfo? Info, GodsEyeNodeState State)? _node;

    /// <summary>A Node.js found on this PC; <c>NpmCli</c> is npm's own script beside it (run with this node, no shell).</summary>
    private sealed record NodeInfo(string Path, int Major, int Minor, int Patch, string Version, string? NpmCli);

    /// <summary>The address the desktop window shows God's Eye View at, while it answers on this PC; otherwise null.</summary>
    public string? ViewUrl => _server is { State: "online" } server ? server.Url : null;

    // ------------------------------------------------------------------ status

    public async Task<GodsEyeStatus> StatusAsync(long after, CancellationToken ct)
    {
        var server = await ProbeAsync(fresh: false, ct);
        var node = await NodeStateAsync(fresh: false, ct);
        var install = _manifest.Read();
        var lan = ReadSettings().Lan;
        lock (_gate)
        {
            var view = install is null ? null : new GodsEyeInstallView(install.Commit, install.Version, install.InstalledAt, install.NodeVersion, install.SetupOk);
            var (seq, lines) = _output.Since(after, ShownLines);
            return new GodsEyeStatus("local", Source, License, LicenseUrl, Notice, options.AppDirectory, options.Port, IsInstalled(install), view,
                node, _job, _processState, server, lan, seq, lines);
        }
    }

    private bool IsInstalled(GodsEyeInstall? install) =>
        install is { SetupOk: true } && File.Exists(Path.Combine(options.AppDirectory, "package.json"))
        && File.Exists(Path.Combine(options.AppDirectory, "node_modules", "vite", "package.json"));

    // ------------------------------------------------------------------ Node.js

    private async Task<GodsEyeNodeState> NodeStateAsync(bool fresh, CancellationToken ct) => (await FindNodeAsync(fresh, ct)).State;

    /// <summary>The best Node.js on this PC (checked again after 30 s, or now when <paramref name="fresh"/>).</summary>
    private async Task<(NodeInfo? Info, GodsEyeNodeState State)> FindNodeAsync(bool fresh, CancellationToken ct)
    {
        var cached = _node;
        if (!fresh && cached is { } c && DateTimeOffset.Now - c.At < TimeSpan.FromSeconds(30))
        {
            return (c.Info, c.State);
        }
        await _nodeLock.WaitAsync(ct);
        try
        {
            NodeInfo? best = null;
            var bestRank = int.MaxValue;
            var seen = new HashSet<string>(OperatingSystem.IsWindows() ? StringComparer.OrdinalIgnoreCase : StringComparer.Ordinal);
            foreach (var exe in NodeCandidates())
            {
                var info = await ProbeNodeAsync(exe, ct);
                if (info is null || !seen.Add(info.Path))
                {
                    continue;
                }
                // a usable npm counts first, then the doctor's verdict: ok, warn, too old
                var rank = (info.NpmCli is null ? 10 : 0) + Classify(info).Level switch { "ok" => 0, "warn" => 1, _ => 2 };
                if (rank < bestRank)
                {
                    best = info;
                    bestRank = rank;
                }
                if (rank == 0)
                {
                    break;
                }
            }
            var state = best is null
                ? new GodsEyeNodeState("missing", null, null, $"Node.js tidak ditemukan. Pasang Node.js 24 LTS dari {NodeDownload}.", null)
                : Describe(best);
            _node = (DateTimeOffset.Now, best, state);
            return (best, state);
        }
        finally
        {
            _nodeLock.Release();
        }
    }

    private IEnumerable<string> NodeCandidates()
    {
        if (!string.IsNullOrWhiteSpace(options.Node))
        {
            yield return options.Node;
        }
        yield return "node";
        if (OperatingSystem.IsWindows())
        {
            foreach (var folder in new[] { Environment.SpecialFolder.ProgramFiles, Environment.SpecialFolder.ProgramFilesX86 })
            {
                var dir = Environment.GetFolderPath(folder);
                if (dir.Length > 0)
                {
                    yield return Path.Combine(dir, "nodejs", "node.exe");
                }
            }
            yield return Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "Programs", "nodejs", "node.exe");
        }
        else
        {
            yield return "/usr/local/bin/node";
            yield return "/opt/homebrew/bin/node";
            yield return "/usr/bin/node";
        }
    }

    private async Task<NodeInfo?> ProbeNodeAsync(string exe, CancellationToken ct)
    {
        if (Path.IsPathRooted(exe) && !File.Exists(exe))
        {
            return null;
        }
        var psi = ChildProcess.StartInfo(exe, new[] { "-e", "process.stdout.write(process.versions.node + '\\n' + process.execPath + '\\n')" }, options.Root);
        using var process = new Process { StartInfo = psi };
        try
        {
            Directory.CreateDirectory(options.Root);
            if (!process.Start())
            {
                return null;
            }
        }
        catch (Win32Exception)
        {
            return null; // not installed
        }
        using var timeout = CancellationTokenSource.CreateLinkedTokenSource(ct);
        timeout.CancelAfter(TimeSpan.FromSeconds(20));
        try
        {
            var errors = process.StandardError.ReadToEndAsync(timeout.Token); // drained so a chatty stderr cannot block
            var output = await process.StandardOutput.ReadToEndAsync(timeout.Token);
            await process.WaitForExitAsync(timeout.Token);
            await errors;
            if (process.ExitCode != 0)
            {
                return null;
            }
            var lines = output.Split('\n', StringSplitOptions.RemoveEmptyEntries | StringSplitOptions.TrimEntries);
            var parts = lines.Length >= 2 ? lines[0].Split('.') : Array.Empty<string>();
            if (parts.Length != 3 || !int.TryParse(parts[0], out var major) || !int.TryParse(parts[1], out var minor)
                || !int.TryParse(parts[2], out var patch) || !File.Exists(lines[1]))
            {
                return null;
            }
            return new NodeInfo(lines[1], major, minor, patch, lines[0], NpmCliBeside(lines[1]));
        }
        catch (OperationCanceledException) when (!ct.IsCancellationRequested)
        {
            ChildProcess.Kill(process, log);
            return null;
        }
        catch (OperationCanceledException)
        {
            ChildProcess.Kill(process, log);
            throw;
        }
    }

    /// <summary>npm-cli.js of the npm that ships with this node: Windows installs keep it in node_modules beside
    /// node.exe, the Unix layout in ../lib/node_modules.</summary>
    private static string? NpmCliBeside(string node)
    {
        var dir = Path.GetDirectoryName(node);
        if (dir is null)
        {
            return null;
        }
        foreach (var candidate in new[]
        {
            Path.Combine(dir, "node_modules", "npm", "bin", "npm-cli.js"),
            Path.Combine(dir, "..", "lib", "node_modules", "npm", "bin", "npm-cli.js"),
        })
        {
            var full = Path.GetFullPath(candidate);
            if (File.Exists(full))
            {
                return full;
            }
        }
        return null;
    }

    /// <summary>The verdict of God's Eye View's setup doctor (scripts/setup-doctor.mjs, classifyNodeVersion).</summary>
    private static (string Level, string Summary) Classify(NodeInfo n) => n switch
    {
        { Major: 24, Minor: >= 14 } => ("ok", "LTS yang didukung God's Eye View"),
        { Major: 26 } => ("ok", "versi yang didukung God's Eye View"),
        { Major: 25 } => ("warn", "bisa dipakai, tetapi Node 25 sudah habis masa dukungannya; disarankan Node 24 LTS"),
        { Major: < 24 } or { Major: 24 } => ("error", "terlalu lama: God's Eye View butuh Node 24.14 atau lebih baru"),
        _ => ("warn", "lebih baru dari yang diuji God's Eye View (yang diuji: Node 24.22.x atau 26.x)"),
    };

    private static GodsEyeNodeState Describe(NodeInfo n)
    {
        var (level, summary) = Classify(n);
        if (n.NpmCli is null && level != "error")
        {
            return new GodsEyeNodeState("error", n.Version, n.Path, $"npm tidak ditemukan bersama Node.js ini. Pasang ulang Node.js dari {NodeDownload}.", null);
        }
        // README of God's Eye View: 24.22.1 or later (26.12.1 or later on 26) includes the October 21, 2026 security fixes
        var behind = (n.Major == 24 && (n.Minor < 22 || (n.Minor == 22 && n.Patch < 1)))
            || (n.Major == 26 && (n.Minor < 12 || (n.Minor == 12 && n.Patch < 1)));
        var advisory = behind && level != "error"
            ? "Disarankan memperbarui ke Node.js 24.22.1+ (atau 26.12.1+): memuat perbaikan keamanan 21 Oktober 2026 yang disebut README God's Eye View."
            : null;
        return new GodsEyeNodeState(level, n.Version, n.Path, summary, advisory);
    }

    // ------------------------------------------------------------------ install

    public async Task<GodsEyeResult> BeginInstallAsync(CancellationToken ct)
    {
        var server = await ProbeAsync(fresh: true, ct);
        lock (_gate)
        {
            if (!_jobTask.IsCompleted)
            {
                return Fail("busy", "Pemasangan God's Eye View sedang berjalan.");
            }
            if (_process is not null)
            {
                return Fail("running", "Hentikan God's Eye View dulu, lalu pasang ulang / perbarui.");
            }
            if (server.State == "online")
            {
                return Fail("external", $"God's Eye View lain sedang berjalan di port {options.Port} PC ini. Tutup dulu, lalu pasang / perbarui.");
            }
            _jobCts?.Dispose();
            _jobCts = CancellationTokenSource.CreateLinkedTokenSource(_stopping.Token);
            _job = new GodsEyeJobState("running", "node", DateTimeOffset.Now, null, null);
            var token = _jobCts.Token;
            _jobTask = Task.Run(() => InstallAsync(token), CancellationToken.None);
        }
        return new GodsEyeResult(true, null, "Pemasangan God's Eye View dimulai.");
    }

    public GodsEyeResult CancelInstall()
    {
        lock (_gate)
        {
            if (_jobTask.IsCompleted || _jobCts is null)
            {
                return Fail("idle", "Tidak ada pemasangan yang berjalan.");
            }
            _jobCts.Cancel();
        }
        return new GodsEyeResult(true, null, "Pemasangan dibatalkan.");
    }

    private async Task InstallAsync(CancellationToken ct)
    {
        try
        {
            Directory.CreateDirectory(options.Root);
            Step("node", "Mencari Node.js 24.14+ atau 26 …");
            var (node, nodeState) = await FindNodeAsync(fresh: true, ct);
            if (node is null)
            {
                throw new LocalAppException($"Node.js tidak ditemukan. Pasang Node.js 24 LTS dari {NodeDownload} (installer Windows, " +
                    "biarkan \"Add to PATH\" tercentang), tutup lalu buka lagi SHARX, kemudian tekan PASANG.");
            }
            if (nodeState.Level == "error" || node.NpmCli is null)
            {
                throw new LocalAppException($"Node.js {node.Version} ({node.Path}): {nodeState.Summary}. Pasang Node.js 24 LTS dari {NodeDownload}, " +
                    "tutup lalu buka lagi SHARX, kemudian tekan PASANG.");
            }
            Line($"Node.js {node.Version}: {node.Path} — {nodeState.Summary}");
            if (nodeState.Advisory is not null)
            {
                Line($"  ! {nodeState.Advisory}");
            }
            Line($"npm: {node.NpmCli}");

            Step("download", $"Mengunduh God's Eye View dari {options.Archive} …");
            var zip = Path.Combine(options.Root, "download.zip");
            string? commit;
            List<string> files;
            try
            {
                await RepoArchive.DownloadAsync(http.CreateClient(HttpName), options.Archive, zip, Limits, "God's Eye View", Line, ct);

                Step("extract", "Membuka arsip …");
                (commit, files) = RepoArchive.Extract(zip, options.StagingDirectory, options.AppDirectory,
                    _manifest.Read()?.Files ?? Array.Empty<string>(), Required, Limits, "God's Eye View", Line, ct);
            }
            finally
            {
                RepoArchive.DeleteFile(zip); // also when the archive is refused or the install is canceled
            }
            var version = PackageVersion();
            Line($"{files.Count} file God's Eye View {version}{(commit is null ? "" : $" (commit {commit[..7]})")} di {options.AppDirectory}");
            // written before npm ci: a later install still knows which files came from the archive
            _manifest.Write(new GodsEyeInstall(commit, version, DateTimeOffset.Now, node.Path, node.Version, options.Archive.ToString(), false, files));

            Step("deps", "npm ci: memasang dependensi persis sesuai package-lock.json God's Eye View (beberapa menit, ±500 MB) …");
            var code = await ChildProcess.RunAsync(NodeStartInfo(node, new[] { node.NpmCli, "ci", "--no-audit", "--no-fund" }), Line, log, ct);
            if (code != 0)
            {
                throw new LocalAppException($"npm ci gagal (exit {code}). Lihat log; periksa koneksi internet lalu tekan PASANG lagi.");
            }

            Step("doctor", "npm run doctor: pemeriksaan resmi God's Eye View …");
            code = await ChildProcess.RunAsync(NodeStartInfo(node, new[] { node.NpmCli, "run", "doctor" }), Line, log, ct);
            if (code != 0)
            {
                throw new LocalAppException("npm run doctor melaporkan bahwa God's Eye View belum siap (lihat log). Perbaiki lalu tekan PASANG lagi.");
            }
            _manifest.Write(new GodsEyeInstall(commit, version, DateTimeOffset.Now, node.Path, node.Version, options.Archive.ToString(), true, files));
            Finish("done", null);
        }
        catch (OperationCanceledException)
        {
            Finish("canceled", "Pemasangan dibatalkan.");
        }
        catch (LocalAppException ex)
        {
            Finish("failed", ex.Message);
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException or HttpRequestException or InvalidDataException or Win32Exception)
        {
            log.LogWarning(ex, "God's Eye View install failed");
            Finish("failed", $"Pemasangan gagal: {ex.Message}");
        }
    }

    /// <summary>The version in the installed package.json; the archive must be God's Eye View's own.</summary>
    private string? PackageVersion()
    {
        try
        {
            using var doc = JsonDocument.Parse(File.ReadAllText(Path.Combine(options.AppDirectory, "package.json")));
            var root = doc.RootElement;
            if (!root.TryGetProperty("name", out var name) || name.GetString() != "gods-eye-view")
            {
                throw new LocalAppException("Arsip ini bukan God's Eye View (nama paket bukan gods-eye-view).");
            }
            return root.TryGetProperty("version", out var v) ? v.GetString() : null;
        }
        catch (JsonException)
        {
            throw new LocalAppException("package.json God's Eye View tidak terbaca.");
        }
    }

    private void Step(string step, string text)
    {
        lock (_gate)
        {
            if (_job is not null)
            {
                _job = _job with { Step = step };
            }
        }
        Line($"▶ {text}");
    }

    private void Finish(string state, string? error)
    {
        lock (_gate)
        {
            if (_job is not null)
            {
                _job = _job with { State = state, Finished = DateTimeOffset.Now, Error = error };
            }
        }
        Line(state == "done" ? "✔ God's Eye View terpasang. Tekan JALANKAN." : $"✖ {error}");
    }

    /// <summary>node with npm's script, in the app folder. The node's folder comes first on PATH: npm scripts and the
    /// doctor call node and npm by name.</summary>
    private ProcessStartInfo NodeStartInfo(NodeInfo node, IEnumerable<string> args)
    {
        var psi = ChildProcess.StartInfo(node.Path, args, options.AppDirectory);
        var path = psi.Environment.TryGetValue("PATH", out var current) ? current : null;
        psi.Environment["PATH"] = string.IsNullOrEmpty(path)
            ? Path.GetDirectoryName(node.Path)!
            : Path.GetDirectoryName(node.Path) + Path.PathSeparator + path;
        // Puppeteer is a devDependency for God's Eye View's own browser QA scripts; its Chrome download is skipped, as in
        // the project's Docker image
        psi.Environment["PUPPETEER_SKIP_DOWNLOAD"] = "1";
        psi.Environment["PUPPETEER_SKIP_CHROMIUM_DOWNLOAD"] = "1";
        psi.Environment["npm_config_update_notifier"] = "false";
        return psi;
    }

    // ------------------------------------------------------------------ run

    public async Task<GodsEyeResult> LaunchAsync(CancellationToken ct)
    {
        var server = await ProbeAsync(fresh: true, ct);
        var install = _manifest.Read();
        var (node, nodeState) = await FindNodeAsync(fresh: true, ct);
        var lan = ReadSettings().Lan;
        lock (_gate)
        {
            if (!_jobTask.IsCompleted)
            {
                return Fail("busy", "Tunggu pemasangan God's Eye View selesai.");
            }
            if (_process is not null)
            {
                return Fail("running", "God's Eye View sudah berjalan.");
            }
            if (!IsInstalled(install))
            {
                return Fail("not_installed", "God's Eye View belum terpasang. Tekan PASANG dulu.");
            }
            if (node?.NpmCli is null || nodeState.Level == "error")
            {
                return Fail("node", $"{nodeState.Summary} Pasang Node.js 24 LTS dari {NodeDownload}.");
            }
            if (server.State == "online")
            {
                return Fail("external", $"God's Eye View lain sudah berjalan di port {options.Port} PC ini (di luar SHARX); tampilannya ada di tab ini.");
            }
            if (server.State == "other")
            {
                return Fail("port_busy", $"Port {options.Port} dipakai program lain. Tutup program itu dulu.");
            }
            // npm run dev, as the README runs it; --host/--port as its "Sharing an instance" section passes them,
            // --strictPort so the server never moves to another port than the one this tab shows
            var host = lan ? "0.0.0.0" : "127.0.0.1";
            var psi = NodeStartInfo(node, new[] { node.NpmCli, "run", "dev", "--", "--host", host, "--port", options.Port.ToString(), "--strictPort" });
            var process = new Process { StartInfo = psi, EnableRaisingEvents = true };
            process.OutputDataReceived += (_, e) => Line(e.Data);
            process.ErrorDataReceived += (_, e) => Line(e.Data);
            process.Exited += (_, _) => OnExited(process);
            try
            {
                process.Start();
            }
            catch (Win32Exception ex)
            {
                process.Dispose();
                return Fail("start_failed", $"God's Eye View gagal dijalankan: {ex.Message}");
            }
            KillOnCloseJob.TryAssign(process, log);
            process.BeginOutputReadLine();
            process.BeginErrorReadLine();
            _process = process;
            _processState = new GodsEyeProcessState("running", process.Id, DateTimeOffset.Now, null, null, lan);
            _server = null;
            Line($"--- God's Eye View dijalankan (pid {process.Id}, {(lan ? "dibagikan di jaringan lokal" : "hanya PC ini")}) ---");
        }
        return new GodsEyeResult(true, null, lan
            ? "God's Eye View dijalankan dan dibagikan di jaringan lokal. Tampil di sini sebentar lagi."
            : "God's Eye View dijalankan. Tampil di sini sebentar lagi.");
    }

    public async Task<GodsEyeResult> StopServerAsync(TimeSpan grace)
    {
        Process? process;
        lock (_gate)
        {
            process = _process;
            if (process is null)
            {
                return Fail("not_running", "God's Eye View tidak sedang dijalankan dari SHARX.");
            }
            _processState = _processState with { State = "stopping" };
        }
        Line("--- menutup God's Eye View ---");
        // a console server has no window to close: the whole tree (npm, the shell, the Vite server) is ended
        ChildProcess.Kill(process, log);
        await ChildProcess.WaitExitAsync(process, grace);
        lock (_gate)
        {
            _server = null;
        }
        return new GodsEyeResult(true, null, "God's Eye View ditutup.");
    }

    /// <summary>Shares God's Eye View on the local network (for the phone) or keeps it on this PC; a running server is
    /// started again with the new choice.</summary>
    public async Task<GodsEyeResult> SetLanAsync(bool enabled, CancellationToken ct)
    {
        lock (_gate)
        {
            if (!_jobTask.IsCompleted)
            {
                return Fail("busy", "Tunggu pemasangan God's Eye View selesai.");
            }
        }
        try
        {
            Directory.CreateDirectory(options.Root);
            var temp = options.SettingsFile + ".tmp";
            File.WriteAllText(temp, JsonSerializer.Serialize(new GodsEyeSettings(enabled)));
            File.Move(temp, options.SettingsFile, overwrite: true);
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException)
        {
            return Fail("io", ex.Message);
        }
        Line(enabled ? "Berbagi di jaringan lokal: AKTIF (berlaku saat God's Eye View dijalankan)." : "Berbagi di jaringan lokal: MATI (hanya PC ini).");
        bool running;
        lock (_gate)
        {
            running = _process is not null;
        }
        if (!running)
        {
            return new GodsEyeResult(true, null, enabled
                ? "Berbagi di jaringan lokal aktif saat God's Eye View dijalankan."
                : "God's Eye View hanya untuk PC ini.");
        }
        await StopServerAsync(TimeSpan.FromSeconds(5));
        // the server of the old process lets go of the port a moment after the process tree ends
        for (var i = 0; i < 20 && (await ProbeAsync(fresh: true, ct)).State != "offline"; i++)
        {
            await Task.Delay(250, ct);
        }
        var started = await LaunchAsync(ct);
        return started.Ok
            ? new GodsEyeResult(true, null, enabled ? "God's Eye View dijalankan ulang dan dibagikan di jaringan lokal." : "God's Eye View dijalankan ulang, hanya untuk PC ini.")
            : started;
    }

    private GodsEyeSettings ReadSettings()
    {
        try
        {
            return File.Exists(options.SettingsFile)
                ? JsonSerializer.Deserialize<GodsEyeSettings>(File.ReadAllText(options.SettingsFile)) ?? new GodsEyeSettings(false)
                : new GodsEyeSettings(false);
        }
        catch (Exception ex) when (ex is IOException or JsonException or UnauthorizedAccessException)
        {
            return new GodsEyeSettings(false); // unreadable: not shared
        }
    }

    private void OnExited(Process process)
    {
        var code = ChildProcess.ExitCode(process);
        lock (_gate)
        {
            if (!ReferenceEquals(_process, process))
            {
                return;
            }
            _process = null;
            _processState = _processState with { State = "exited", Pid = null, ExitCode = code, Exited = DateTimeOffset.Now };
            _server = null;
        }
        Line($"--- God's Eye View berhenti (exit {code?.ToString() ?? "?"}) ---");
        // the last output lines may still be on their way; the handle is released after them
        _ = Task.Delay(TimeSpan.FromSeconds(3)).ContinueWith(_ => process.Dispose(), TaskScheduler.Default);
    }

    // ------------------------------------------------------------------ server

    /// <summary>Asks the port whether God's Eye View answers there (cached for 1.5 s unless <paramref name="fresh"/>).</summary>
    public async Task<GodsEyeServerState> ProbeAsync(bool fresh, CancellationToken ct)
    {
        var cached = _server;
        if (!fresh && cached is not null && DateTimeOffset.Now - cached.Checked < TimeSpan.FromSeconds(1.5))
        {
            return cached;
        }
        await _probeLock.WaitAsync(ct);
        try
        {
            var url = $"http://127.0.0.1:{options.Port}/";
            string state;
            string? detail = null;
            try
            {
                using var response = await _probe.GetAsync(url, HttpCompletionOption.ResponseHeadersRead, ct);
                var code = (int)response.StatusCode;
                if (response.IsSuccessStatusCode && (await ReadPrefixAsync(response, 65536, ct)).Contains("<title>God's Eye View</title>", StringComparison.Ordinal))
                {
                    state = "online";
                }
                else
                {
                    state = "other";
                    detail = $"Port {options.Port} menjawab HTTP {code}, bukan God's Eye View.";
                }
            }
            catch (HttpRequestException)
            {
                state = "offline";
            }
            catch (TaskCanceledException) when (!ct.IsCancellationRequested)
            {
                state = "offline";
                detail = "Server tidak menjawab dalam 5 detik.";
            }
            bool lan;
            lock (_gate)
            {
                lan = _process is not null && _processState.Lan;
            }
            var lanIp = state == "online" && lan ? LocalNetwork.LanAddress() : null;
            var result = new GodsEyeServerState(state, state == "online" ? url : null, lanIp is null ? null : $"http://{lanIp}:{options.Port}/", detail, DateTimeOffset.Now);
            lock (_gate)
            {
                _server = result;
            }
            return result;
        }
        finally
        {
            _probeLock.Release();
        }
    }

    private static async Task<string> ReadPrefixAsync(HttpResponseMessage response, int limit, CancellationToken ct)
    {
        await using var stream = await response.Content.ReadAsStreamAsync(ct);
        var buffer = new byte[limit];
        var total = 0;
        int read;
        while (total < limit && (read = await stream.ReadAsync(buffer.AsMemory(total, limit - total), ct)) > 0)
        {
            total += read;
        }
        return Encoding.UTF8.GetString(buffer, 0, total);
    }

    private void Line(string? text) => _output.Line(text);

    private static GodsEyeResult Fail(string error, string message) => new(false, error, message);

    // ------------------------------------------------------------------ lifetime

    Task IHostedService.StartAsync(CancellationToken cancellationToken)
    {
        _output.Open(options.LogFile, log);
        return Task.CompletedTask;
    }

    async Task IHostedService.StopAsync(CancellationToken cancellationToken)
    {
        _stopping.Cancel();
        Task job;
        lock (_gate)
        {
            job = _jobTask;
        }
        // the desktop app gives the whole gateway 10 s to stop; whatever is left still ends with the kill-on-close job
        await Task.WhenAny(job, Task.Delay(TimeSpan.FromSeconds(3), CancellationToken.None));
        await StopServerAsync(TimeSpan.FromSeconds(4));
        _output.Dispose();
    }

    public void Dispose()
    {
        _probe.Dispose();
        _jobCts?.Dispose();
        _stopping.Dispose();
        _probeLock.Dispose();
        _nodeLock.Dispose();
        _output.Dispose();
    }
}
