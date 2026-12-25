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
fake.Reply("/request?take=50&skip=0&filter=processing&sort=modified", """
    {"pageInfo":{"page":1,"pageSize":50,"results":2},"results":[
      {"type":"movie","id":9,"status":2,"media":{"tmdbId":9,"status":3,"downloadStatus":[
       {"status":"downloading","timeLeft":"00:00:30","size":1000,"sizeLeft":750}]}},
      {"type":"tv","id":10,"status":2,"media":{"tmdbId":11,"status":3,"downloadStatus":[
       {"status":"paused","message":"sample-private-details","title":"sample-private-details"}]}}]}
    """);
var active = await client.ListAsync(progressOnly:true, filter:"processing");
Check(active["items"]![0]!["remainingBytes"]!.GetValue<long>() == 750);
Check(active["items"]![1]!["transferState"]!.GetValue<string>() == "paused" && !active.ToJsonString().Contains("sample-private-details"));
foreach (var value in new[] {"unknown","failed&skip=2","latest"})
{
    try { await client.ListAsync(filter:value); throw new Exception("Invalid filter accepted."); }
    catch (ArgumentException) { }
}
fake.Reply("/movie/11?language=en-US", """{"id":11,"collection":{"id":8}}""");
fake.Reply("/collection/8?language=en-US", """
    {"id":8,"name":"Saga","parts":[{"id":11,"title":"One"},{"id":12,"title":"Two","mediaInfo":{"status":5}},
    {"id":12},{"id":13,"adult":true},{"id":14,"mediaType":"tv"}]}
    """);
var movies = (await client.CollectionAsync(11))["items"]!.AsArray();
Check(movies.Count == 2 && movies[0]!["canRequest"] == null && movies[0]!["collectionName"]!.GetValue<string>() == "Saga");
Check(movies[1]!["status"]!.GetValue<string>() == "Available");
fake.Reply("/movie/11?language=en-US", """{"id":11,"collection":{"id":8}}""");
fake.Reply("/collection/8?language=en-US", """{"id":8,"name":"Other","parts":[{"id":12}]}""");
try { await client.CollectionAsync(11); throw new Exception("Unrelated collection accepted."); }
catch (InvalidOperationException) { }
fake.Reply("/tv/19/season/3?language=en-US", """
    {"seasonNumber":3,"episodes":[{"seasonNumber":2,"episodeNumber":1},
      {"seasonNumber":3,"episodeNumber":1,"airDate":"2025-02-01","overview":"spoiler"},
      {"seasonNumber":3,"episodeNumber":2,"airDate":"undated"}]}
    """);
var episodes = (await client.EpisodesAsync(19,3))["items"]!.AsArray();
Check(episodes.Count == 2 && episodes[0]!["airDate"]!.GetValue<string>() == "2025-02-01" &&
    episodes[0]!["overview"] == null && episodes[1]!["airDate"] == null);
const string ratedMovie = """{"id":27,"title":"Same Name","releaseDate":"2021-02-01","mediaInfo":{"status":5},"voteAverage":7.8}""";
fake.Reply("/movie/27?language=en-US", ratedMovie);
Check((await client.TitleAsync("movie", 27))["criticsScore"] == null);
foreach (var (response, expected) in new (string, int?)[] {
    ("""{"title":"Same Name","year":2021,"criticsScore":0,"audienceScore":88,"url":"ignore-me"}""", 0),
    ("""{"title":"Same Name","year":2021,"criticsScore":100}""", 100),
    ("""{"title":"Same Name","year":2020,"criticsScore":67}""", null),
    ("""{"title":"Other Name","year":2021,"criticsScore":67}""", null),
    ("""{"title":"Same Name","year":2021,"criticsScore":101}""", null),
    ("""{"title":"Same Name","year":2021,"criticsScore":-1}""", null),
    ("""{"title":"Same Name","year":2021,"criticsScore":54.2}""", null),
    ("""{"title":"Same Name","year":2021,"audienceScore":79}""", null),
    ("bad response", null)
})
{
    fake.Reply("/movie/27?language=en-US", ratedMovie);
    fake.Reply("/movie/27/ratings", response);
    var rated = await client.TitleAsync("movie", 27, critics: true);
    Check(rated["criticsScore"]?.GetValue<int>() == expected && rated["rating"]!.GetValue<double>() == 7.8 &&
        !rated.ToJsonString().Contains("ignore-me") && !rated.ContainsKey("audienceScore"));
}
const string movieWithId = """{"id":27,"title":"Same Name","releaseDate":"2021-02-01","imdbId":"tt1234567","mediaInfo":{"status":5}}""";
const string validScores = """
    {"rt":{"title":"Same Name","year":2021,"criticsScore":0,"audienceScore":100},
     "imdb":{"url":"https://www.imdb.com/title/tt1234567/","criticsScore":7.4,"criticsScoreCount":2200}}
    """;
foreach (var (movieData, body, imdb, critics, audience) in new (string, string, double?, int?, int?)[] {
    (movieWithId, validScores, 7.4, 0, 100),
    (ratedMovie, validScores, 7.4, 0, 100),
    (movieWithId, validScores.Replace("tt1234567", "tt7654321"), null, 0, 100),
    (movieWithId, validScores.Replace("Same Name", "Other Name"), 7.4, null, null),
    (movieWithId, validScores.Replace("2021", "2020"), 7.4, null, null),
    (ratedMovie, validScores.Replace("imdb.com", "imdb.com.example.org"), null, 0, 100),
    (ratedMovie, validScores.Replace("tt1234567", "tt1234567/trailer"), null, 0, 100),
    (movieWithId, validScores.Replace("7.4", "0").Replace("100", "101"), null, 0, null),
    (movieWithId, validScores.Replace("7.4", "10.1").Replace("100", "0"), null, 0, 0),
    (movieWithId, "{}", null, null, null)
})
{
    fake.Reply("/movie/27?language=en-US", movieData);
    fake.Reply("/movie/27/ratingscombined", body);
    var scores = await client.TitleAsync("movie", 27, ratings: true, critics: true);
    Check(scores["imdbRating"]?.GetValue<double>() == imdb && scores["criticsScore"]?.GetValue<int>() == critics &&
        scores["audienceScore"]?.GetValue<int>() == audience && !scores.ToJsonString().Contains("imdb.com"));
}
const string ratedShow = """{"id":27,"name":"Same Name","originalName":"Original","firstAirDate":"2021-02-01","mediaInfo":{"status":5},"externalIds":{"imdbId":"tt1234567"}}""";
fake.Reply("/tv/27?language=en-US", ratedShow);
Check((await client.TitleAsync("tv", 27, critics: true))["criticsScore"] == null);

foreach (var (ratingName, certified) in new[] { ("Certified Fresh", true), ("Fresh", false), ("", false) })
{
    fake.Reply("/movie/27?language=en-US", ratedMovie);
    fake.Reply("/movie/27/ratingscombined", $$"""{"rt":{"title":"Same Name","year":2021,"criticsScore":99,"criticsRating":"{{ratingName}}"} }""");
    var movieScores = await client.TitleAsync("movie", 27, ratings: true);
    Check((movieScores["certifiedFresh"]?.GetValue<bool>() == true) == certified);
}
fake.Reply("/tv/27/season/3?language=en-US", """
    {"seasonNumber":3,"episodes":[
      {"id":41,"showId":27,"seasonNumber":3,"episodeNumber":1,"airDate":"2025-01-01","voteAverage":7.65,"voteCount":12},
      {"id":43,"showId":27,"seasonNumber":3,"episodeNumber":3,"airDate":"2025-01-03","voteAverage":1,"voteCount":1},
      {"id":44,"showId":28,"seasonNumber":3,"episodeNumber":4,"voteAverage":8.4,"voteCount":24},
      {"id":45,"showId":27,"seasonNumber":3,"episodeNumber":5,"voteAverage":0,"voteCount":0},
      {"id":46,"showId":27,"seasonNumber":3,"episodeNumber":6,"voteAverage":10.2,"voteCount":12}]}
    """);
var episodeList = (await client.EpisodesAsync(27, 3))["items"]!.AsArray();
Check(episodeList.Count == 5 && episodeList[0]!["tmdbId"]!.GetValue<int>() == 41 &&
    episodeList[0]!["rating"]!.GetValue<double>() == 7.7 && episodeList[1]!["number"]!.GetValue<int>() == 3 &&
    episodeList[1]!["airDate"]!.GetValue<string>() == "2025-01-03" && episodeList[1]!["tmdbId"] == null &&
    episodeList[2]!["tmdbId"] == null && episodeList.Skip(1).All(ep => ep!["rating"] == null));

const string ratingsVariable = "SILKFIN_IMDB_RATINGS";
var originalFile = Environment.GetEnvironmentVariable(ratingsVariable);
var ratingsFile = Path.GetTempFileName();
try
{
    Environment.SetEnvironmentVariable(ratingsVariable, ratingsFile);
    await File.WriteAllTextAsync(ratingsFile, "tt1234567\t7.6\ntt7654321\t6.8\ntt12345678\t10.1\ntt12345679\t8.7\textra\n");
    foreach (var (rtTitle, year, matches) in new[] { ("Same Name", 2021, true), ("Original", 2021, true), ("Original", 2022, false), ("Other", 2021, false) })
    {
        fake.Reply("/tv/27?language=en-US", ratedShow);
        fake.Reply("/tv/27/ratings", $$"""{"title":"{{rtTitle}}","year":{{year}},"criticsScore":88,"audienceScore":0,"criticsRating":"Certified Fresh"}""");
        var tvScores = await client.TitleAsync("tv", 27, ratings: true);
        Check(tvScores["imdbRating"]?.GetValue<double>() == 7.6 && !tvScores.ContainsKey("certifiedFresh") &&
            tvScores["criticsScore"]?.GetValue<int>() == (matches ? 88 : null) &&
            tvScores["audienceScore"]?.GetValue<int>() == (matches ? 0 : null));
    }
    fake.Reply("/tv/27?language=en-US", ratedShow);
    fake.Reply("/tv/27/ratings", "bad response");
    Check((await client.TitleAsync("tv", 27, ratings: true))["imdbRating"]?.GetValue<double>() == 7.6);

    var batch = await ImdbRatings.QueryAsync("tt1234567,tt12345678,tt12345679,tt9999999");
    Check(batch["scores"]!.AsObject().Count == 1 && batch["scores"]!["tt1234567"]!.GetValue<double>() == 7.6);
    var maxBatch = string.Join(",", Enumerable.Range(1234567, 64).Select(id => "tt" + id));
    Check((await ImdbRatings.QueryAsync(maxBatch))["scores"]!.AsObject().Count == 1);
    foreach (var invalid in new[] { "", "../file", "tt123456", "tt12345678901", "tt1234567\n", "tt1234567,", "tt1234567,tt1234567", maxBatch + ",tt9999999" })
    {
        try { await ImdbRatings.QueryAsync(invalid); throw new Exception("Invalid IMDb IDs accepted."); }
        catch (ArgumentException) { }
    }
    using (var oversized = File.OpenWrite(ratingsFile)) oversized.SetLength(4 * 1024 * 1024 + 1);
    Check((await ImdbRatings.QueryAsync("tt1234567"))["scores"]!.AsObject().Count == 0);
    File.Delete(ratingsFile);
    Check((await ImdbRatings.QueryAsync("tt1234567"))["scores"]!.AsObject().Count == 0);
    Environment.SetEnvironmentVariable(ratingsVariable, null);
    Check((await ImdbRatings.QueryAsync("tt1234567"))["scores"]!.AsObject().Count == 0);
}
finally
{
    File.Delete(ratingsFile);
    Environment.SetEnvironmentVariable(ratingsVariable, originalFile);
}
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
