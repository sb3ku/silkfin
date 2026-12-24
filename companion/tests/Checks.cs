using System.Net;
using System.Text.Json;
using System.Text.Json.Nodes;
using Silkfin.Seerr;

static void Check(bool success)
{
    if (!success) throw new Exception("Companion assertion failed.");
}

static Settings Parse(string url) => Settings.Parse(JsonSerializer.Serialize(new
{
    SeerrUrl = url, SeerrKey = "sample", UserId = Guid.NewGuid().ToString("N"), DeviceId = "test"
}));

foreach (var url in new[] { "https://user@example.com", "http://example.org", "https://example.org?x=y", "file:///test" })
{
    try { Parse(url); throw new Exception("Unsafe URL accepted."); }
    catch (InvalidOperationException) { }
}
Check(Parse("http://127.0.0.1:5055/").SeerrUrl == "http://127.0.0.1:5055/api/v1");
using var fake = new Stub();
var client = new SeerrRequests(new Services(Parse("https://example.org/seerr/"), fake));
fake.Reply("/discover/movies?watchProviders=8&watchRegion=GB&genre=28&voteAverageGte=7&voteCountGte=50&primaryReleaseDateGte=2026-01-01&primaryReleaseDateLte=2026-12-31&sortBy=popularity.desc&page=1",
    """{"page":1,"totalPages":2,"results":[{"mediaType":"movie","id":9,"title":"Test"}]}""");
var page = await client.BrowseAsync("movie", 1, 8, "GB", 28, 2026, 7, null);
Check(page["items"]!.AsArray().Count == 1 && page["hasMore"]!.GetValue<bool>());
fake.Reply("/discover/tv?firstAirDateGte=2028-02-01&firstAirDateLte=2028-02-29&sortBy=first_air_date.asc&page=1",
    """{"page":1,"totalPages":0,"results":[]}""");
Check((await client.BrowseAsync("tv", 1, null, null, null, null, null, "2028-02"))["items"]!.AsArray().Count == 0);
fake.Reply("/request?take=50", """{"results":[{"type":"movie","id":3,"status":1,"canRemove":true,"media":{"tmdbId":9,"status":2}}]}""");
fake.Reply("/movie/9?language=en-US", """{"id":9,"title":"Test"}""");
var list = await client.ListAsync();
var row = list["items"]![0]!;
Check(row["canManage"]!.GetValue<bool>() && row["canDeleteRequest"] == null && row["canRemoveFromRadarr"] == null);
try { await client.ActAsync(3, "delete"); throw new Exception("Unexpected action accepted."); }
catch (ArgumentException) { }
Check(fake.Empty);
Console.WriteLine("Config validation, catalog, pagination, request permissions and action validation passed.");

sealed class Stub : HttpMessageHandler
{
    readonly Queue<(string Path, string Body)> replies = new();
    public void Reply(string path, string body) => replies.Enqueue((path, body));
    public bool Empty => replies.Count == 0;
    protected override Task<HttpResponseMessage> SendAsync(HttpRequestMessage request, CancellationToken token)
    {
        var next = replies.Dequeue();
        if (request.Method != HttpMethod.Get || request.RequestUri?.AbsoluteUri != "https://example.org/seerr/api/v1" + next.Path)
            throw new Exception("Unexpected test request " + request.RequestUri?.PathAndQuery);
        return Task.FromResult(new HttpResponseMessage(HttpStatusCode.OK) { Content = new StringContent(next.Body) });
    }
}
