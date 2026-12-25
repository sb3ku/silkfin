using System.Net.Http.Json;
using System.Text.Json;
using System.Text.Json.Nodes;

namespace Silkfin.Seerr;

internal sealed record Settings(string SeerrKey, string SeerrUrl, Guid UserId, string DeviceId)
{
    internal static Settings Read()
    {
        var path = Environment.GetEnvironmentVariable("SILKFIN_CONFIG_FILE") ?? Path.Combine(Environment.GetEnvironmentVariable("CREDENTIALS_DIRECTORY")
            ?? throw new InvalidOperationException(), "silkfin.json");
        return Parse(File.ReadAllText(path));
    }

    internal static Settings Parse(string json)
    {
        var properties = JsonSerializer.Deserialize<Dictionary<string, string>>(json)
            ?? throw new InvalidOperationException();
        string Required(string name) => properties.TryGetValue(name, out var value) && !string.IsNullOrWhiteSpace(value)
            ? value : throw new InvalidOperationException();
        // Jellyfin returns compact IDs. System.Text.Json's Guid converter only accepts hyphenated IDs.
        var id = Required(nameof(UserId));
        if ((!Guid.TryParseExact(id, "N", out var user) && !Guid.TryParseExact(id, "D", out user)) || user == Guid.Empty)
            throw new InvalidOperationException();
        if (!Uri.TryCreate(Required(nameof(SeerrUrl)), UriKind.Absolute, out var url)
            || !(url.Scheme == "https" || (url.Scheme == "http" && url.IsLoopback))
            || url.UserInfo != "" || url.Fragment != "" || url.Query != "" || url.Host == "")
            throw new InvalidOperationException();
        return new Settings(Required(nameof(SeerrKey)), url.AbsoluteUri.TrimEnd('/') + "/api/v1", user, Required(nameof(DeviceId)));
    }
}

internal sealed class Services(Settings settings, HttpMessageHandler? handler = null)
{
    private readonly HttpClient _client = new(handler ?? new SocketsHttpHandler
    {
        AllowAutoRedirect = false, UseProxy = false, UseCookies = false,
        ConnectTimeout = TimeSpan.FromSeconds(4), PooledConnectionLifetime = TimeSpan.FromMinutes(5)
    }) { Timeout = TimeSpan.FromSeconds(18), MaxResponseContentBufferSize = 5 * 1024 * 1024 };

    internal readonly Settings Config = settings;
    internal static readonly Lazy<Services> Live = new(() => new(Settings.Read()));
    internal static readonly Lazy<SeerrRequests> Requests = new(() => new(Live.Value));
    internal static readonly SemaphoreSlim Writes = new(1, 1);

    internal Task<JsonNode> SeerrAsync(HttpMethod method, string path, JsonNode? body = null, CancellationToken token = default) =>
        SendAsync(Config.SeerrUrl, Config.SeerrKey, method, path, body, token);

    private async Task<JsonNode> SendAsync(string root, string key, HttpMethod method, string path, JsonNode? body, CancellationToken token = default)
    {
        var url = new Uri(root + path);
        if (!path.StartsWith('/') || path.StartsWith("//", StringComparison.Ordinal)
            || !url.AbsoluteUri.StartsWith(root + "/", StringComparison.Ordinal)) throw new ArgumentException();
        using var request = new HttpRequestMessage(method, url);
        request.Headers.Add("X-Api-Key", key);
        if (body != null) request.Content = JsonContent.Create(body);
        using var result = await _client.SendAsync(request, token);
        result.EnsureSuccessStatusCode();
        var data = await result.Content.ReadAsByteArrayAsync(token);
        return data.Length == 0 ? new JsonObject() : JsonNode.Parse(data) ?? new JsonObject();
    }
}
