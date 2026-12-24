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
fake.Reply("/discover/tv?withRuntimeGte=20&withRuntimeLte=45&language=pl&firstAirDateGte=1990-01-01&firstAirDateLte=1999-12-31&sortBy=popularity.desc&page=1",
    """{"page":1,"totalPages":0,"results":[]}""");
await client.BrowseAsync("tv", 1, null, null, null, null, null, null, 1990, 20, 45, "pl");
foreach (var (decade, year, min, max, lang) in new (int, int?, int, int, string)[] {
    (1991, null, 20, 45, "en"), (1980, 1982, 20, 45, "en"), (2000, null, 60, 30, "en"),
    (1980, null, 20, 45, "en&"), (1980, null, 20, 45, "p1"), (1980, null, 0, 45, "en") })
{
    try
    {
        await client.BrowseAsync("movie", 1, null, null, null, year, null, null, decade, min, max, lang);
        throw new Exception("Invalid filter accepted.");
    }
    catch (ArgumentException) { }
}
fake.Reply("/request?take=50", """
    {"results":[{"type":"movie","id":4,"status":2,"media":{"tmdbId":9,"status":3,"downloadStatus":[
      {"status":"downloading","timeLeft":"01:02:03","size":1000,"sizeLeft":750,"downloadId":"sample-private-id"}]}},
      {"type":"tv","id":5,"status":2,"media":{"tmdbId":11,"status":3,"downloadStatus":[
      {"status":"downloading","estimatedCompletionTime":"1990-01-01T00:00:00Z","timeLeft":"05:00:00"}]}}]}
    """);
var progress = await client.ListAsync(progressOnly: true);
Check(progress["items"]![0]!["etaSeconds"]!.GetValue<int>() == 3723);
Check(progress["items"]![0]!["downloadPercent"]!.GetValue<int>() == 25);
Check(progress["items"]![1]!["etaSeconds"] == null && !progress.ToJsonString().Contains("sample-private-id"));
fake.Reply("/tv/15?language=en-US", """
    {"id":15,"name":"Show","firstAirDate":"2015-03-01","mediaInfo":{"status":4,"seasons":[{"seasonNumber":1,"status":5}]},
    "seasons":[{"seasonNumber":0,"airDate":"2090-01-02","episodeCount":1},{"seasonNumber":1,"airDate":"2015-03-01","episodeCount":3},
    {"seasonNumber":2,"airDate":"2016-03-01","episodeCount":9},{"seasonNumber":3,"airDate":"2090-02-01","episodeCount":10},
    {"seasonNumber":4,"airDate":"undated"}]}
    """);
var show = await client.TitleAsync("tv", 15, seasonsOnly: true);
Check(show["availableSeasons"]!.ToJsonString() == "[2]" && show["upcomingSeasons"]!.AsArray().Count == 1);
Check(show["upcomingSeasons"]![0]!["number"]!.GetValue<int>() == 3 && show["canRequest"] == null);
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
