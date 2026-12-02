using SmcTerminal.Gateway.Services;

namespace SmcTerminal.Gateway;

/// <summary>
/// /api/godseye: install, start and stop God's Eye View on this PC, share it on the local network, and read its state
/// for the GOD'S EYE tab. These requests download and run a program, so they are accepted only from the app's own page
/// on this PC (<see cref="LocalPage"/>).
/// </summary>
public static class GodsEyeApi
{
    public static void MapGodsEyeApi(this WebApplication app)
    {
        var eye = app.MapGroup("/api/godseye").AddEndpointFilter(LocalPage.Only("Kontrol GOD'S EYE hanya dari aplikasi SHARX di PC ini."));
        eye.MapGet("/status", async (long? after, GodsEyeService service, CancellationToken ct) =>
            Results.Json(await service.StatusAsync(after ?? 0, ct)));
        eye.MapPost("/install", async (GodsEyeService service, CancellationToken ct) => Reply(await service.BeginInstallAsync(ct)));
        eye.MapPost("/cancel", (GodsEyeService service) => Reply(service.CancelInstall()));
        eye.MapPost("/start", async (GodsEyeService service, CancellationToken ct) => Reply(await service.LaunchAsync(ct)));
        eye.MapPost("/stop", async (GodsEyeService service) => Reply(await service.StopServerAsync(TimeSpan.FromSeconds(10))));
        eye.MapPost("/lan", async (LanRequest body, GodsEyeService service, CancellationToken ct) =>
            Reply(await service.SetLanAsync(body.Enabled, ct)));
    }

    public sealed record LanRequest(bool Enabled);

    private static IResult Reply(GodsEyeResult result) => result.Ok
        ? Results.Json(new { ok = true, message = result.Message })
        : Results.Json(new { error = result.Error, message = result.Message }, statusCode: StatusCodes.Status409Conflict);
}
