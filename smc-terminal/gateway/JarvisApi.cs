using System.Net;
using SmcTerminal.Gateway.Services;

namespace SmcTerminal.Gateway;

/// <summary>
/// /api/jarvis: install, start and stop Mark LVII on this PC and read its state for the JARVIS tab. These requests
/// download and run a program, so they are accepted only from the app's own page on this PC (<see cref="LocalPage"/>).
/// </summary>
public static class JarvisApi
{
    public static void MapJarvisApi(this WebApplication app)
    {
        var jarvis = app.MapGroup("/api/jarvis").AddEndpointFilter(LocalPage.Only("Kontrol JARVIS hanya dari aplikasi SHARX di PC ini."));
        jarvis.MapGet("/status", async (long? after, JarvisService service, CancellationToken ct) =>
            Results.Json(await service.StatusAsync(after ?? 0, ct)));
        jarvis.MapPost("/install", async (JarvisService service, CancellationToken ct) => Reply(await service.BeginInstallAsync(ct)));
        jarvis.MapPost("/cancel", (JarvisService service) => Reply(service.CancelInstall()));
        jarvis.MapPost("/start", async (JarvisService service, CancellationToken ct) => Reply(await service.LaunchAsync(ct)));
        jarvis.MapPost("/stop", async (JarvisService service) => Reply(await service.StopJarvisAsync(TimeSpan.FromSeconds(10))));
        // PC → phone: JARVIS on the phone (SHARX Android) accepts requests from a paired PC
        jarvis.MapPost("/phone/pair", async (PhonePairRequest body, JarvisService service, CancellationToken ct) =>
            Reply(await service.PairPhoneAsync(body.Address, body.Key, ct)));
        jarvis.MapPost("/phone/command", async (PhoneCommandRequest body, JarvisService service, CancellationToken ct) =>
            Reply(await service.PhoneCommandAsync(body.Text, ct)));
        jarvis.MapPost("/phone/unpair", (JarvisService service) => Reply(service.UnpairPhone()));
    }

    public sealed record PhonePairRequest(string? Address, string? Key);

    public sealed record PhoneCommandRequest(string? Text);

    private static IResult Reply(JarvisResult result) => result.Ok
        ? Results.Json(new { ok = true, message = result.Message })
        : Results.Json(new { error = result.Error, message = result.Message }, statusCode: StatusCodes.Status409Conflict);
}

/// <summary>
/// Requests that download and run programs on this PC (the JARVIS and GOD'S EYE tabs) are accepted only from the app's
/// own page on the loopback address: the Host must be loopback (a DNS name rebound to 127.0.0.1 is refused), the
/// connection must come from this PC, and changes need the <c>X-Sharx-Action</c> header, which a page of another site
/// cannot send without a CORS preflight that the gateway never approves.
/// </summary>
public static class LocalPage
{
    public const string ActionHeader = "X-Sharx-Action";

    /// <summary>The endpoint filter; <paramref name="refusal"/> is the message of a refused request.</summary>
    public static Func<EndpointFilterInvocationContext, EndpointFilterDelegate, ValueTask<object?>> Only(string refusal) =>
        async (context, next) =>
        {
            var http = context.HttpContext;
            var request = http.Request;
            var remote = http.Connection.RemoteIpAddress;
            var change = !HttpMethods.IsGet(request.Method) && !HttpMethods.IsHead(request.Method);
            var site = request.Headers["Sec-Fetch-Site"].ToString();
            if (!IsLoopbackHost(request.Host.Host) || remote is null || !IPAddress.IsLoopback(remote)
                || (change && (request.Headers[ActionHeader] != "1" || site is "cross-site" or "same-site")))
            {
                return Results.Json(new { error = "forbidden", message = refusal }, statusCode: StatusCodes.Status403Forbidden);
            }
            return await next(context);
        };

    private static bool IsLoopbackHost(string host)
    {
        if (host.Equals("localhost", StringComparison.OrdinalIgnoreCase))
        {
            return true;
        }
        return IPAddress.TryParse(host.Trim('[', ']'), out var address) && IPAddress.IsLoopback(address);
    }
}
