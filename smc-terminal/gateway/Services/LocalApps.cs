using System.ComponentModel;
using System.Diagnostics;
using System.IO.Compression;
using System.Net;
using System.Net.NetworkInformation;
using System.Net.Sockets;
using System.Text;
using System.Text.Json;
using System.Text.RegularExpressions;

namespace SmcTerminal.Gateway.Services;

// Shared by the tabs that install another program from its GitHub repository archive and run it on this PC
// (JARVIS: Mark LVII, GOD'S EYE: God's Eye View): the download and unpacking, the child processes and their output
// log, the install manifest and the PC's address on the local network.

/// <summary>A failed install or run step; its message is shown in the tab as it is.</summary>
public sealed class LocalAppException(string message) : Exception(message);

/// <summary>Size limits of a repository archive and its contents.</summary>
public sealed record ArchiveLimits(long MaxArchiveBytes, long MaxExtractedBytes, int MaxEntries);

public static class RepoArchive
{
    private static readonly StringComparison PathComparison = OperatingSystem.IsWindows() ? StringComparison.OrdinalIgnoreCase : StringComparison.Ordinal;

    /// <summary>Downloads <paramref name="url"/> to <paramref name="target"/> (through a .part file), within the size limit
    /// and 10 minutes. <paramref name="label"/> names the program in messages.</summary>
    public static async Task DownloadAsync(HttpClient client, Uri url, string target, ArchiveLimits limits, string label,
        Action<string?> line, CancellationToken ct)
    {
        using var timeout = CancellationTokenSource.CreateLinkedTokenSource(ct);
        timeout.CancelAfter(TimeSpan.FromMinutes(10));
        var tooLarge = $"Arsip {label} lebih besar dari {limits.MaxArchiveBytes >> 20} MB; unduhan dihentikan.";
        using var response = await client.GetAsync(url, HttpCompletionOption.ResponseHeadersRead, timeout.Token);
        if (!response.IsSuccessStatusCode)
        {
            throw new LocalAppException($"Unduhan {label} gagal: HTTP {(int)response.StatusCode} dari {response.RequestMessage?.RequestUri?.Host}.");
        }
        if (response.Content.Headers.ContentLength > limits.MaxArchiveBytes)
        {
            throw new LocalAppException(tooLarge);
        }
        var part = target + ".part";
        long done = 0;
        try
        {
            await using (var source = await response.Content.ReadAsStreamAsync(timeout.Token))
            await using (var file = File.Create(part))
            {
                var buffer = new byte[81920];
                var step = Math.Max(1L << 20, limits.MaxArchiveBytes / 100);
                var report = step;
                int read;
                while ((read = await source.ReadAsync(buffer, timeout.Token)) > 0)
                {
                    done += read;
                    if (done > limits.MaxArchiveBytes)
                    {
                        throw new LocalAppException(tooLarge);
                    }
                    await file.WriteAsync(buffer.AsMemory(0, read), timeout.Token);
                    if (done >= report)
                    {
                        line($"  {done / 1048576.0:0.0} MB");
                        report += step;
                    }
                }
            }
            File.Move(part, target, overwrite: true);
        }
        finally
        {
            DeleteFile(part); // a broken or canceled download leaves nothing behind
        }
        line($"Terunduh {done / 1024.0:0} KB.");
    }

    /// <summary>
    /// Unpacks a GitHub archive (one top folder) into <paramref name="staging"/>, then moves its files over
    /// <paramref name="appDirectory"/>. Files the user or the program created there are not in the archive and stay;
    /// files of the <paramref name="previous"/> archive that this one no longer has are removed. Returns the commit
    /// GitHub wrote into the zip comment and the archive's files, relative to the app folder.
    /// </summary>
    public static (string? Commit, List<string> Files) Extract(string zipPath, string staging, string appDirectory,
        IReadOnlyCollection<string> previous, IReadOnlyList<string> required, ArchiveLimits limits, string label,
        Action<string?> line, CancellationToken ct)
    {
        if (Directory.Exists(staging))
        {
            Directory.Delete(staging, recursive: true);
        }
        Directory.CreateDirectory(staging);
        try
        {
            return Unpack(zipPath, staging, appDirectory, previous, required, limits, label, line, ct);
        }
        finally
        {
            DeleteDirectory(staging); // the unpacked copy: also when the archive is refused or the install is canceled
        }
    }

    private static (string? Commit, List<string> Files) Unpack(string zipPath, string staging, string appDirectory,
        IReadOnlyCollection<string> previous, IReadOnlyList<string> required, ArchiveLimits limits, string label,
        Action<string?> line, CancellationToken ct)
    {
        var stagingRoot = Path.GetFullPath(staging) + Path.DirectorySeparatorChar;
        var files = new List<string>();
        using (var archive = ZipFile.OpenRead(zipPath))
        {
            if (archive.Entries.Count == 0 || archive.Entries.Count > limits.MaxEntries)
            {
                throw new LocalAppException($"Arsip {label} tidak valid.");
            }
            var first = archive.Entries[0].FullName;
            var slash = first.IndexOf('/');
            if (slash <= 0)
            {
                throw new LocalAppException($"Arsip {label} tidak berisi folder proyek.");
            }
            var prefix = first[..(slash + 1)];
            long total = 0;
            foreach (var entry in archive.Entries)
            {
                ct.ThrowIfCancellationRequested();
                if (!entry.FullName.StartsWith(prefix, StringComparison.Ordinal))
                {
                    throw new LocalAppException($"Arsip {label} berisi file di luar folder proyek.");
                }
                var relative = entry.FullName[prefix.Length..];
                if (relative.Length == 0 || relative.EndsWith('/'))
                {
                    continue; // folder entry
                }
                var target = SafePath(stagingRoot, relative) ?? throw new LocalAppException($"Arsip {label} berisi path tidak aman: {relative}");
                total += entry.Length;
                if (total > limits.MaxExtractedBytes)
                {
                    throw new LocalAppException($"Isi arsip {label} terlalu besar.");
                }
                Directory.CreateDirectory(Path.GetDirectoryName(target)!);
                entry.ExtractToFile(target, overwrite: true);
                files.Add(relative);
            }
        }
        foreach (var name in required)
        {
            if (!files.Contains(name))
            {
                throw new LocalAppException($"Arsip ini bukan {label} ({name} tidak ada).");
            }
        }
        var commit = ZipComment(zipPath);

        var appRoot = Path.GetFullPath(appDirectory) + Path.DirectorySeparatorChar;
        Directory.CreateDirectory(appDirectory);
        foreach (var relative in files)
        {
            var target = SafePath(appRoot, relative)!;
            Directory.CreateDirectory(Path.GetDirectoryName(target)!);
            File.Move(SafePath(stagingRoot, relative)!, target, overwrite: true);
        }
        var current = new HashSet<string>(files, StringComparer.Ordinal);
        foreach (var stale in previous.Where(f => !current.Contains(f)))
        {
            var path = SafePath(appRoot, stale);
            if (path is not null && File.Exists(path))
            {
                File.Delete(path);
                line($"  dihapus (tidak ada lagi di {label}): {stale}");
            }
        }
        return (commit, files);
    }

    /// <summary>Removes a file this code downloaded, if it is there. A file still in use (an antivirus scan) stays; the next
    /// download writes over it.</summary>
    public static void DeleteFile(string path)
    {
        try
        {
            if (File.Exists(path))
            {
                File.Delete(path);
            }
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException)
        {
        }
    }

    /// <summary>Removes a folder this code unpacked, if it is there. One still in use stays; the next install empties it first.</summary>
    private static void DeleteDirectory(string path)
    {
        try
        {
            if (Directory.Exists(path))
            {
                Directory.Delete(path, recursive: true);
            }
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException)
        {
        }
    }

    /// <summary>The full path of an archive-relative path inside <paramref name="root"/>, or null when it would leave it.</summary>
    public static string? SafePath(string root, string relative)
    {
        if (relative.Length == 0 || relative.Contains('\0') || Path.IsPathRooted(relative) || relative.Contains(':'))
        {
            return null;
        }
        var full = Path.GetFullPath(Path.Combine(root, relative.Replace('/', Path.DirectorySeparatorChar)));
        return full.StartsWith(root, PathComparison) ? full : null;
    }

    /// <summary>GitHub writes the commit of an archive into the zip comment (end-of-central-directory record).</summary>
    public static string? ZipComment(string path)
    {
        using var stream = File.OpenRead(path);
        var length = (int)Math.Min(stream.Length, 22 + 65535);
        var buffer = new byte[length];
        stream.Seek(-length, SeekOrigin.End);
        stream.ReadExactly(buffer);
        for (var i = length - 22; i >= 0; i--)
        {
            if (buffer[i] != 0x50 || buffer[i + 1] != 0x4b || buffer[i + 2] != 5 || buffer[i + 3] != 6)
            {
                continue;
            }
            var size = buffer[i + 20] | (buffer[i + 21] << 8);
            if (i + 22 + size > length)
            {
                return null;
            }
            var comment = Encoding.ASCII.GetString(buffer, i + 22, size).Trim();
            return comment.Length == 40 && comment.All(Uri.IsHexDigit) ? comment.ToLowerInvariant() : null;
        }
        return null;
    }
}

/// <summary>Child processes of a tab: started without a window, their output in the tab's log, killed as a tree.</summary>
public static class ChildProcess
{
    public static ProcessStartInfo StartInfo(string exe, IEnumerable<string> args, string workingDirectory)
    {
        var psi = new ProcessStartInfo(exe)
        {
            WorkingDirectory = workingDirectory,
            UseShellExecute = false,
            CreateNoWindow = true, // no console window
            RedirectStandardOutput = true,
            RedirectStandardError = true,
            StandardOutputEncoding = Encoding.UTF8,
            StandardErrorEncoding = Encoding.UTF8,
        };
        foreach (var arg in args)
        {
            psi.ArgumentList.Add(arg);
        }
        return psi;
    }

    /// <summary>Runs one install step with its output in the log; cancelling kills its whole process tree.</summary>
    public static async Task<int> RunAsync(ProcessStartInfo psi, Action<string?> line, ILogger log, CancellationToken ct)
    {
        using var process = new Process { StartInfo = psi };
        process.OutputDataReceived += (_, e) => line(e.Data);
        process.ErrorDataReceived += (_, e) => line(e.Data);
        try
        {
            process.Start();
        }
        catch (Win32Exception ex)
        {
            throw new LocalAppException($"Tidak bisa menjalankan {Path.GetFileName(psi.FileName)}: {ex.Message}");
        }
        KillOnCloseJob.TryAssign(process, log);
        process.BeginOutputReadLine();
        process.BeginErrorReadLine();
        try
        {
            await process.WaitForExitAsync(ct);
            return process.ExitCode;
        }
        catch (OperationCanceledException)
        {
            Kill(process, log);
            throw;
        }
    }

    public static async Task<bool> WaitExitAsync(Process process, TimeSpan timeout)
    {
        using var cts = new CancellationTokenSource(timeout);
        try
        {
            await process.WaitForExitAsync(cts.Token);
            return true;
        }
        catch (OperationCanceledException)
        {
            return false;
        }
        catch (InvalidOperationException)
        {
            return true;
        }
    }

    public static void Kill(Process process, ILogger log)
    {
        try
        {
            if (!process.HasExited)
            {
                process.Kill(entireProcessTree: true);
            }
        }
        catch (Exception ex) when (ex is InvalidOperationException or Win32Exception or NotSupportedException)
        {
            log.LogDebug("kill: {Message}", ex.Message);
        }
    }

    /// <summary>The exit code of a process that has exited, or null.</summary>
    public static int? ExitCode(Process process)
    {
        try
        {
            return process.ExitCode;
        }
        catch (InvalidOperationException)
        {
            return null;
        }
    }
}

/// <summary>
/// The output of a tab's install and program: the last 400 lines for the tab (each with a sequence number, so the
/// tab asks only for new ones) and every line appended to a log file.
/// </summary>
public sealed partial class OutputLog : IDisposable
{
    private const int KeptLines = 400;
    private readonly object _gate = new();
    private readonly LinkedList<(long Seq, string Text)> _lines = new();
    private StreamWriter? _writer;
    private long _seq;

    [GeneratedRegex(@"\x1B\[[0-9;?]*[ -/]*[@-~]")]
    private static partial Regex AnsiEscape();

    /// <summary>Opens the log file for appending; a file over 5 MB is moved to .old first.</summary>
    public void Open(string file, ILogger log)
    {
        try
        {
            Directory.CreateDirectory(Path.GetDirectoryName(file)!);
            var info = new FileInfo(file);
            if (info.Exists && info.Length > 5_000_000)
            {
                File.Move(file, file + ".old", overwrite: true);
            }
            var writer = new StreamWriter(new FileStream(file, FileMode.Append, FileAccess.Write, FileShare.ReadWrite), Encoding.UTF8)
            {
                AutoFlush = true,
            };
            lock (_gate)
            {
                _writer?.Dispose();
                _writer = writer;
            }
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException)
        {
            log.LogWarning("log {File} unavailable: {Message}", file, ex.Message);
        }
    }

    public void Line(string? text)
    {
        if (text is null)
        {
            return;
        }
        // progress bars redraw with carriage returns; only the last state of a line is kept
        var line = text.TrimEnd('\r');
        var cr = line.LastIndexOf('\r');
        var clean = AnsiEscape().Replace(cr >= 0 ? line[(cr + 1)..] : line, "").TrimEnd();
        if (clean.Length == 0)
        {
            return;
        }
        if (clean.Length > 500)
        {
            clean = clean[..500] + " …";
        }
        lock (_gate)
        {
            _lines.AddLast((++_seq, clean));
            while (_lines.Count > KeptLines)
            {
                _lines.RemoveFirst();
            }
            _writer?.WriteLine($"{DateTimeOffset.Now:yyyy-MM-dd HH:mm:ss} {clean}");
        }
    }

    /// <summary>The number of the last line and at most <paramref name="max"/> lines after <paramref name="after"/>.</summary>
    public (long Seq, IReadOnlyList<string> Lines) Since(long after, int max)
    {
        lock (_gate)
        {
            var lines = _lines.Where(l => l.Seq > after).Select(l => l.Text).ToList();
            return (_seq, lines.Count > max ? lines[^max..] : lines);
        }
    }

    public void Dispose()
    {
        lock (_gate)
        {
            _writer?.Dispose();
            _writer = null;
        }
    }
}

/// <summary>A tab's small JSON file (installed.json), read again only when it changed on disk.</summary>
public sealed class JsonFile<T>(string path, ILogger log) where T : class
{
    private readonly object _gate = new();
    private (DateTime Stamp, T? Value) _cache;

    public T? Read()
    {
        DateTime stamp;
        try
        {
            stamp = File.Exists(path) ? File.GetLastWriteTimeUtc(path) : DateTime.MinValue;
        }
        catch (IOException)
        {
            return null;
        }
        lock (_gate)
        {
            if (_cache.Stamp == stamp && stamp != DateTime.MinValue)
            {
                return _cache.Value;
            }
        }
        T? value = null;
        if (stamp != DateTime.MinValue)
        {
            try
            {
                value = JsonSerializer.Deserialize<T>(File.ReadAllText(path));
            }
            catch (Exception ex) when (ex is IOException or JsonException or UnauthorizedAccessException)
            {
                log.LogWarning("{File} unreadable: {Message}", Path.GetFileName(path), ex.Message);
            }
        }
        lock (_gate)
        {
            _cache = (stamp, value);
        }
        return value;
    }

    public void Write(T value)
    {
        var temp = path + ".tmp";
        File.WriteAllText(temp, JsonSerializer.Serialize(value, new JsonSerializerOptions { WriteIndented = true }));
        File.Move(temp, path, overwrite: true);
    }
}

public static class LocalNetwork
{
    /// <summary>The PC's address on the local network, for the phone. Connecting a UDP socket sends no packet: the
    /// system only picks the outgoing interface. Without a route, the first private IPv4 address of an active adapter.</summary>
    public static string? LanAddress()
    {
        try
        {
            using var socket = new Socket(AddressFamily.InterNetwork, SocketType.Dgram, ProtocolType.Udp);
            socket.Connect(new IPEndPoint(IPAddress.Parse("8.8.8.8"), 53));
            if (socket.LocalEndPoint is IPEndPoint endpoint && !IPAddress.IsLoopback(endpoint.Address) && !endpoint.Address.Equals(IPAddress.Any))
            {
                return endpoint.Address.ToString();
            }
        }
        catch (SocketException)
        {
            // no default route
        }
        try
        {
            return NetworkInterface.GetAllNetworkInterfaces()
                .Where(n => n.OperationalStatus == OperationalStatus.Up && n.NetworkInterfaceType != NetworkInterfaceType.Loopback)
                .SelectMany(n => n.GetIPProperties().UnicastAddresses)
                .Select(a => a.Address)
                .FirstOrDefault(a => a.AddressFamily == AddressFamily.InterNetwork && IsPrivate(a))?.ToString();
        }
        catch (NetworkInformationException)
        {
            return null;
        }
    }

    public static bool IsPrivate(IPAddress address)
    {
        var b = address.GetAddressBytes();
        return b[0] == 10 || (b[0] == 172 && b[1] is >= 16 and <= 31) || (b[0] == 192 && b[1] == 168);
    }
}
