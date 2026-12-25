using System.Text.Json.Nodes;
using Jellyfin.Api.Extensions;
using Jellyfin.Data;
using Jellyfin.Database.Implementations.Enums;
using MediaBrowser.Common.Api;
using MediaBrowser.Controller.Library;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Mvc;
using Microsoft.Extensions.Logging;

namespace Silkfin.Seerr;

[ApiController, Route("Silkfin"), Authorize(Policy = Policies.RequiresElevation)]
[ResponseCache(NoStore = true, Location = ResponseCacheLocation.None)]
public sealed class SilkfinController(IUserManager users, ILogger<SilkfinController> log) : ControllerBase
{
    private bool Authorized()
    {
        var cfg = Services.Live.Value.Config;
        var owner = User.GetUserId() == cfg.UserId;
        var device = User.GetDeviceId() == cfg.DeviceId;
        var client = User.GetClient() == "Silkfin";
        if (!owner || !device || !client)
        {
            log.LogWarning("Silkfin pairing mismatch. Owner {Owner}, device {Device}, client {Client}", owner, device, client);
            return false;
        }
        var user = users.GetUserById(cfg.UserId);
        return user != null && user.HasPermission(PermissionKind.IsAdministrator)
            && !user.HasPermission(PermissionKind.IsDisabled);
    }

    private async Task<IActionResult> Run(Func<Task<JsonObject>> action, bool write = false)
    {
        try
        {
            if (!Authorized()) return Forbid();
            if (write && !await Services.Writes.WaitAsync(TimeSpan.FromSeconds(1))) return Conflict();
            try { return Content((await action()).ToJsonString(), "application/json"); }
            finally { if (write) Services.Writes.Release(); }
        }
        catch (ArgumentException) { return BadRequest(); }
        catch (InvalidOperationException) { return Conflict(); }
        catch (Exception ex)
        {
            log.LogWarning("Silkfin service unavailable ({Failure})", ex.GetType().Name);
            return StatusCode(502);
        }
    }

    [HttpGet("Capabilities")]
    public Task<IActionResult> Capabilities() => Run(() =>
    {
        return Task.FromResult(new JsonObject { ["requests"] = true, ["filters"] = true, ["advancedFilters"] = true, ["libraryTools"] = true, ["imdbRatings"] = true, ["remove"] = false });
    });

    [HttpGet("Imdb")]
    public Task<IActionResult> Imdb([FromQuery] string ids) =>
        Run(() => ImdbRatings.QueryAsync(ids, HttpContext.RequestAborted));

    [HttpGet("Search")]
    public Task<IActionResult> Search([FromQuery] string query) => Run(() => Services.Requests.Value.SearchAsync(query));

    [HttpGet("Discover")]
    public Task<IActionResult> Discover([FromQuery] string? section = null, [FromQuery] int page = 1) =>
        Run(() => Services.Requests.Value.DiscoverAsync(section, page));

    [HttpGet("Browse")]
    public Task<IActionResult> Browse([FromQuery] string type, [FromQuery] int page = 1,
        [FromQuery] int? provider = null, [FromQuery] string? region = null, [FromQuery] int? genre = null,
        [FromQuery] int? year = null, [FromQuery] int? rating = null, [FromQuery] string? month = null,
        [FromQuery] int? decade = null, [FromQuery] int? minRuntime = null, [FromQuery] int? maxRuntime = null,
        [FromQuery] string? language = null) =>
        Run(() => Services.Requests.Value.BrowseAsync(type, page, provider, region, genre, year, rating, month,
            decade, minRuntime, maxRuntime, language));

    [HttpGet("Requests")]
    public Task<IActionResult> Requests([FromQuery] int page = 1, [FromQuery] bool pending = false, [FromQuery] string? filter = null) =>
        Run(() => Services.Requests.Value.ListAsync(page: page, pending: pending, filter: filter));

    [HttpGet("Progress")]
    public Task<IActionResult> Progress([FromQuery] int page = 1, [FromQuery] bool pending = false, [FromQuery] string? filter = null) =>
        Run(() => Services.Requests.Value.ListAsync(progressOnly: true, page: page, pending: pending, filter: filter));

    [HttpGet("Collection")]
    public Task<IActionResult> Collection(int tmdbId) => Run(() => Services.Requests.Value.CollectionAsync(tmdbId));

    [HttpGet("Episodes")]
    public Task<IActionResult> Episodes(int tmdbId, int season) => Run(() => Services.Requests.Value.EpisodesAsync(tmdbId, season));

    [HttpGet("Title")]
    public Task<IActionResult> Title(string type, int tmdbId, [FromQuery] bool seasonsOnly = false,
        [FromQuery] bool critics = false, [FromQuery] bool ratings = false) =>
        Run(() => Services.Requests.Value.TitleAsync(type, tmdbId, seasonsOnly, critics, ratings, HttpContext.RequestAborted));

    [HttpPost("Request")]
    public Task<IActionResult> RequestTitle(string type, int tmdbId, string? seasons = null, int? profileId = null) =>
        Run(() => Services.Requests.Value.RequestAsync(type, tmdbId, seasons, profileId), write: true);

    [HttpPost("Requests/{id:int}/{actionName}")]
    public Task<IActionResult> UpdateRequest(int id, string actionName) =>
        Run(() => Services.Requests.Value.ActAsync(id, actionName), write: true);

}
