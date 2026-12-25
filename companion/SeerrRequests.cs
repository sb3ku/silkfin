using System.Globalization;
using System.Text.Json;
using System.Text.Json.Nodes;
using System.Text.RegularExpressions;

namespace Silkfin.Seerr;

internal sealed class SeerrRequests(Services services)
{
    // Seerr has separate numeric status codes for requests and library media.
    internal enum RequestState { Pending = 1, Approved, Declined, Failed, Completed }
    private enum MediaState { Unknown = 1, Pending, Processing, Partial, Available, Blocklisted, Deleted }

    private readonly record struct Key(string Type, int Id);
    private sealed record Metadata(string Title, int? Year, string? Poster,
        string? ReleaseDate, Dictionary<int, string> SeasonDates, DateTime Expires);
    private readonly Dictionary<Key, Metadata> _metadata = new();
    private readonly SemaphoreSlim _listing = new(1, 1);
    private readonly SemaphoreSlim _mutation = new(1, 1);

    // Like Seerr's poster badge, show one active transfer, not the progress of a whole series.
    private static void AddProgress(JsonObject item, JsonNode? media, bool is4k = false)
    {
        if (Text(item["status"]) is not ("Processing" or "Partial")) return;
        var transfers = Objects(media?[is4k ? "downloadStatus4k" : "downloadStatus"]);
        var transfer = transfers.FirstOrDefault(d => Text(d["status"]).Equals("downloading", StringComparison.OrdinalIgnoreCase));
        if (transfer == null)
        {
            // Never forward downloader messages, release names, hostnames or paths to the TV.
            var reason = transfers.Select(d => Text(d["status"]).ToLowerInvariant() switch
            {
                "queued" or "pending" => "queued",
                "paused" => "paused",
                "stalled" or "stalleddl" => "stalled",
                "failed" or "error" or "warning" => "attention",
                "completed" or "importpending" or "importing" => "import",
                _ => null
            }).FirstOrDefault(r => r != null);
            if (reason != null) item["transferState"] = reason;
            return;
        }
        // An ETA applies only to this active transfer. Never expose the source download record.
        var finish = Text(transfer["estimatedCompletionTime"]);
        var eta = DateTimeOffset.TryParse(finish, CultureInfo.InvariantCulture, DateTimeStyles.AssumeUniversal, out var end)
            ? end - DateTimeOffset.UtcNow
            : TimeSpan.TryParseExact(Text(transfer["timeLeft"]), "c", CultureInfo.InvariantCulture, out var leftTime)
                ? leftTime : TimeSpan.Zero;
        if (eta.TotalSeconds is > 0 and <= 2592000) item["etaSeconds"] = (int)Math.Ceiling(eta.TotalSeconds);
        if (transfer["size"] is not JsonValue total || !total.TryGetValue<long>(out var bytes) || bytes <= 0 ||
            transfer["sizeLeft"] is not JsonValue left || !left.TryGetValue<long>(out var remaining) ||
            remaining < 0 || remaining > bytes) return;
        item["remainingBytes"] = remaining;
        item["downloadPercent"] = (int)Math.Round((bytes - remaining) * 100m / bytes, MidpointRounding.AwayFromZero);
    }

    private const int PageSize = 50;
    private const int MaxPage = 500;

    public async Task<JsonObject> ListAsync(bool progressOnly = false, int page = 1, bool pending = false, string? filter = null)
    {
        if (filter != null && (pending || filter is not ("completed" or "processing" or "failed" or "unavailable")))
            throw new ArgumentException("Invalid activity filter.");
        if (page is < 1 or > MaxPage) throw new ArgumentException("Invalid request page.");
        int skip = (page - 1) * PageSize;
        var path = $"/request?take={PageSize}";
        if (pending || filter != null || skip != 0) path += $"&skip={skip}";
        if (pending) path += "&filter=pending";
        if (filter != null) path += $"&filter={filter}&sort=modified";

        await _listing.WaitAsync();
        try
        {
            var response = await services.SeerrAsync(HttpMethod.Get, path);
            if (response["results"] is not JsonArray results || results.Count > PageSize)
                throw new InvalidOperationException("Invalid Seerr request list.");
            int total = results.Count;
            // Accept an unpaged short first response from older servers. Never infer an empty approval
            // queue from an unfiltered response, or silently truncate a paged result.
            if (response["pageInfo"] is JsonObject info)
            {
                if (Number(info["page"]) != page || Number(info["pageSize"]) != PageSize ||
                    info["results"] is not JsonValue count || !count.TryGetValue<int>(out total) || total < 0 ||
                    results.Count != Math.Clamp(total - skip, 0, PageSize))
                    throw new InvalidOperationException("Inconsistent Seerr request page.");
            }
            else if (pending || filter != null || page != 1 || results.Count == PageSize)
                throw new InvalidOperationException("Missing Seerr request pagination.");

            var rows = Results(response)
                .Select(r => (Request: r, Key: new Key(Text(r["type"]), Number(r["media"]?["tmdbId"]))))
                .Where(r => r.Key.Type is "movie" or "tv" && r.Key.Id > 0 && Number(r.Request["id"]) > 0)
                .ToList();
            if (rows.Count != results.Count || rows.Select(r => Number(r.Request["id"])).Distinct().Count() != rows.Count ||
                (pending && rows.Any(r => (RequestState)Number(r.Request["status"]) != RequestState.Pending)))
                throw new InvalidOperationException("Unexpected Seerr request rows.");

            // Bound the descriptive cache across Home and Activity. Never cache approval or availability.
            var keys = rows.Select(r => r.Key).ToHashSet();
            if (!progressOnly && _metadata.Count + keys.Count > 250)
                foreach (var key in _metadata.Where(x => !keys.Contains(x.Key)).OrderBy(x => x.Value.Expires)
                             .Take(PageSize).Select(x => x.Key).ToList()) _metadata.Remove(key);

            var missing = keys.Where(k => !progressOnly && (!_metadata.TryGetValue(k, out var m) || m.Expires <= DateTime.UtcNow));
            foreach (var batch in missing.Chunk(4))
            {
                var fetched = await Task.WhenAll(batch.Select(async k => (Key: k, Data: await HydrateAsync(k))));
                foreach (var entry in fetched)
                    _metadata[entry.Key] = entry.Data;
            }

            var items = new JsonArray();
            foreach (var (request, key) in rows)
            {
                var state = (RequestState)Number(request["status"]);
                var is4k = request["is4k"]?.GetValue<bool>() == true;
                var media = (MediaState)Number(request["media"]?[is4k ? "status4k" : "status"]);
                var status = state switch
                {
                    RequestState.Pending => "Pending",
                    RequestState.Declined => "Declined",
                    RequestState.Failed => "Failed",
                    RequestState.Completed when media == MediaState.Deleted => "Deleted",
                    RequestState.Completed => "Available",
                    _ when media == MediaState.Available => "Available",
                    _ when media == MediaState.Partial => "Partial",
                    _ => "Processing"
                };
                var item = progressOnly
                    ? new JsonObject { ["type"] = key.Type, ["tmdbId"] = key.Id, ["status"] = status }
                    : Item(key, _metadata[key], status);
                item["id"] = Number(request["id"]);
                AddProgress(item, request["media"], is4k);
                items.Add(item);
                if (progressOnly)
                {
                    item["is4k"] = is4k;
                    continue;
                }
                if (is4k) item["title"] = $"{item["title"]} · 4K";
                item["canManage"] = state == RequestState.Pending;
                item["canCancel"] = state == RequestState.Pending;
                item["seasons"] = SeasonArray(SeasonNumbers(request));
                if (filter == "unavailable" && key.Type == "tv")
                {
                    var dates = new JsonArray();
                    foreach (var number in SeasonNumbers(request).Distinct().Order())
                        if (_metadata[key].SeasonDates.TryGetValue(number, out var airDate))
                            dates.Add(new JsonObject { ["number"] = number, ["airDate"] = airDate });
                    item["upcomingSeasons"] = dates;
                }
                item["requestState"] = state.ToString();
                item["profileName"] = Text(request["profileName"]);
                item["requestedAt"] = Text(request["createdAt"]);
                var name = Text(request["requestedBy"]?["displayName"]).Trim();
                if (name.Length is > 0 and <= 48 && !name.Contains('@') && !name.Any(char.IsControl))
                    item["requestedBy"] = name;
            }
            return new JsonObject
            {
                ["items"] = items, ["page"] = page, ["total"] = total, ["pending"] = pending, ["filter"] = filter,
                ["hasMore"] = page < MaxPage && skip + results.Count < total
            };
        }
        finally { _listing.Release(); }
    }

    private sealed record Shelf(string Key, string Title, string Path);
    private static readonly Shelf[] Shelves =
    [
        new("trending", "Trending now", "trending"),
        new("movies", "Popular movies", "movies"),
        new("series", "Popular TV shows", "tv"),
        new("upcoming", "Upcoming movies", "movies/upcoming"),
        new("topmovies", "Top rated movies", "movies?sortBy=vote_average.desc&voteCountGte=1000"),
        new("topseries", "Top rated TV shows", "tv?sortBy=vote_average.desc&voteCountGte=1000")
    ];

    public async Task<JsonObject> BrowseAsync(string type, int page, int? provider, string? region,
        int? genre, int? year, int? rating, string? month,
        int? decade = null, int? minRuntime = null, int? maxRuntime = null, string? language = null)
    {
        if (type is not ("movie" or "tv") || page is < 1 or > MaxPage ||
            provider is <= 0 or > 99999 || genre is <= 0 or > 99999 || rating is < 1 or > 10 ||
            year is < 1900 or > 2100 || (month != null && year != null) ||
            (decade != null && (decade is < 1900 or > 2090 || decade % 10 != 0 || year != null || month != null)) ||
            minRuntime is < 1 or > 1440 || maxRuntime is < 1 or > 1440 || minRuntime > maxRuntime ||
            (language != null && (language.Length != 2 || !language.All(char.IsAsciiLetterLower))) ||
            (region != null && (region.Length != 2 || !region.All(char.IsAsciiLetterUpper))) ||
            (provider != null && region == null)) throw new ArgumentException();

        var query = new List<string>();
        var movie = type == "movie";
        if (provider != null) query.Add($"watchProviders={provider}&watchRegion={region}");
        if (genre != null) query.Add($"genre={genre}");
        if (rating != null) query.Add($"voteAverageGte={rating}&voteCountGte=50");
        if (minRuntime != null) query.Add($"withRuntimeGte={minRuntime}");
        if (maxRuntime != null) query.Add($"withRuntimeLte={maxRuntime}");
        if (language != null) query.Add($"language={language}");
        if (month != null || year != null || decade != null)
        {
            var date = movie ? "primaryReleaseDate" : "firstAirDate";
            if (!DateTime.TryParseExact(month ?? $"{year ?? decade}-01", "yyyy-MM", CultureInfo.InvariantCulture,
                DateTimeStyles.None, out var start) || start.Year is < 1900 or > 2100) throw new ArgumentException();
            var end = start.AddMonths(decade != null ? 120 : month == null ? 12 : 1).AddDays(-1);
            query.Add(FormattableString.Invariant($"{date}Gte={start:yyyy-MM-dd}&{date}Lte={end:yyyy-MM-dd}"));
        }
        query.Add(month == null ? "sortBy=popularity.desc" :
            movie ? "sortBy=primary_release_date.asc" : "sortBy=first_air_date.asc");
        var path = (movie ? "movies?" : "tv?") + string.Join('&', query);
        return await LoadShelfAsync(new Shelf("browse", "Browse", path), page)
            ?? throw new HttpRequestException("Catalog unavailable.");
    }

    public async Task<JsonObject> DiscoverAsync(string? section, int page)
    {
        if (page is < 1 or > 500 || (section == null && page != 1)) throw new ArgumentException();
        var selected = section == null ? Shelves : Shelves.Where(s => s.Key == section).ToArray();
        if (selected.Length == 0) throw new ArgumentException();

        // Keep the remaining shelves usable when a single upstream feed is offline.
        var rows = new JsonArray();
        foreach (var row in await Task.WhenAll(selected.Select(s => LoadShelfAsync(s, page))))
            if (row != null) rows.Add(row);
        if (rows.Count == 0) throw new HttpRequestException("No discovery feeds are available.");
        return new JsonObject { ["shelves"] = rows };
    }

    private async Task<JsonObject?> LoadShelfAsync(Shelf shelf, int page)
    {
        try
        {
            // Seerr treats 'language' as an original-language filter on these routes.
            var separator = shelf.Path.Contains('?') ? '&' : '?';
            var result = await services.SeerrAsync(HttpMethod.Get, $"/discover/{shelf.Path}{separator}page={page}");
            if (Number(result["page"]) != page) return null;
            var items = new JsonArray();
            var seen = new HashSet<Key>();
            foreach (var title in Results(result))
            {
                var key = new Key(Text(title["mediaType"]), Number(title["id"]));
                if (key.Type is not ("movie" or "tv") || key.Id <= 0 ||
                    title["adult"]?.GetValue<bool>() == true || !seen.Add(key)) continue;
                items.Add(Describe(key, title, false));
            }
            if (items.Count == 0 && shelf.Key != "browse") return null;
            return new JsonObject
            {
                ["key"] = shelf.Key, ["title"] = shelf.Title, ["page"] = page,
                ["hasMore"] = page < Math.Min(500, Number(result["totalPages"])), ["items"] = items
            };
        }
        catch (Exception ex) when (ex is HttpRequestException or OperationCanceledException or JsonException or InvalidOperationException)
        {
            return null;
        }
    }

    public async Task<JsonObject> SearchAsync(string query)
    {
        query = query?.Trim() ?? "";
        if (query.Length is < 1 or > 150 || query.Any(char.IsControl))
            throw new ArgumentException("Enter a title of 1 to 150 characters.");

        var page = await services.SeerrAsync(HttpMethod.Get, $"/search?query={Uri.EscapeDataString(query)}&page=1&language=en-US");
        var items = new JsonArray();
        foreach (var result in Results(page))
        {
            var key = new Key(Text(result["mediaType"]), Number(result["id"]));
            if (key.Type is "movie" or "tv" && key.Id > 0)
                items.Add(Describe(key, result, false));
        }
        return new JsonObject { ["items"] = items };
    }

    // Resolve the collection through a movie on the server and verify it contains that movie.
    public async Task<JsonObject> CollectionAsync(int tmdbId)
    {
        var movie = await ReadTitleAsync(ValidateKey("movie", tmdbId));
        var collection = Number(movie["collection"]?["id"]);
        var items = new JsonArray();
        var result = new JsonObject { ["items"] = items };
        if (collection <= 0) return result;
        var source = await services.SeerrAsync(HttpMethod.Get, $"/collection/{collection}?language=en-US");
        if (Number(source["id"]) != collection || source["parts"] is not JsonArray parts || parts.Count > 500 ||
            !Objects(parts).Any(p => Number(p["id"]) == tmdbId)) throw new InvalidOperationException();
        var name = Text(source["name"]).Trim();
        var seen = new HashSet<int>();
        foreach (var part in Objects(parts))
        {
            var id = Number(part["id"]);
            if (id <= 0 || !seen.Add(id) || part["adult"]?.GetValue<bool>() == true ||
                Text(part["mediaType"]) is not ("" or "movie")) continue;
            var summary = Describe(new Key("movie", id), part, false);
            if (name.Length is > 0 and <= 160 && !name.Any(char.IsControl)) summary["collectionName"] = name;
            summary.Remove("canRequest");
            items.Add(summary);
        }
        return result;
    }

    public async Task<JsonObject> EpisodesAsync(int tmdbId, int season)
    {
        if (tmdbId <= 0 || season is < 1 or > 9999) throw new ArgumentException();
        var data = await services.SeerrAsync(HttpMethod.Get, $"/tv/{tmdbId}/season/{season}?language=en-US");
        if (Number(data["seasonNumber"]) != season || data["episodes"] is not JsonArray episodes ||
            episodes.Count > 5000) throw new InvalidOperationException();
        var items = new JsonArray();
        var seen = new HashSet<int>();
        foreach (var ep in Objects(episodes))
        {
            var number = Number(ep["episodeNumber"]);
            if (Number(ep["seasonNumber"]) != season || number <= 0 || !seen.Add(number)) continue;
            var item = new JsonObject { ["number"] = number, ["airDate"] = CatalogDate(ep["airDate"]) };
            items.Add(item);
            // Seerr's TVDB adapter supplies TVDB IDs and a synthetic single vote of 1.
            var votes = Number(ep["voteCount"]);
            var average = ep["voteAverage"] is JsonValue score && score.TryGetValue<double>(out var value) ? value : 0;
            var id = Number(ep["id"]);
            if (Number(ep["showId"]) != tmdbId || id <= 0 || (votes == 1 && average == 1)) continue;
            item["tmdbId"] = id;
            if (votes > 0 && average is > 0 and <= 10)
                item["rating"] = Math.Round(average, 1, MidpointRounding.AwayFromZero);
        }
        return new JsonObject { ["items"] = items };
    }

    public async Task<JsonObject> TitleAsync(string type, int tmdbId, bool seasonsOnly = false,
        bool critics = false, bool ratings = false, CancellationToken token = default)
    {
        if (seasonsOnly && type != "tv") throw new ArgumentException();
        var key = ValidateKey(type, tmdbId);
        var source = await ReadTitleAsync(key, token);
        var title = Describe(key, source, true);
        if (seasonsOnly)
        {
            // A calendar lookup cannot supply submission rights. Re-read the title to request a season.
            var summary = Item(key, ReadMetadata(key, source), Text(title["status"]));
            summary["availableSeasons"] = title["availableSeasons"]?.DeepClone();
            summary["upcomingSeasons"] = title["upcomingSeasons"]?.DeepClone();
            return summary;
        }
        // The extra request is opt-in and overlaps the existing quality profile lookup.
        var scores = ratings || (critics && key.Type == "movie")
            ? RatingsAsync(key, ratings && key.Type == "movie", token) : null;
        if (title["canRequest"]?.GetValue<bool>() == true)
        {
            if (LinkedSeries(key, source)) title["usesExistingProfile"] = true;
            else await AddProfilesAsync(key, title);
        }
        if (scores != null && await scores is JsonObject result) AddScores(title, source, result, ratings);
        if (ratings && key.Type == "tv")
        {
            var id = Text((source["externalIds"] as JsonObject)?["imdbId"] ?? source["imdbId"]);
            if ((source["imdbId"] == null || Text(source["imdbId"]) == id) &&
                await ImdbRatings.ScoreAsync(id, token) is double score)
                title["imdbRating"] = score;
        }
        return title;
    }

    private async Task<JsonObject?> RatingsAsync(Key key, bool combined, CancellationToken token)
    {
        using var timeout = CancellationTokenSource.CreateLinkedTokenSource(token);
        timeout.CancelAfter(TimeSpan.FromMilliseconds(1500));
        try
        {
            var route = combined ? "ratingscombined" : "ratings";
            return await services.SeerrAsync(HttpMethod.Get, $"/{key.Type}/{key.Id}/{route}", token: timeout.Token) as JsonObject;
        }
        catch (Exception ex) when (ex is HttpRequestException or OperationCanceledException or JsonException or InvalidOperationException)
        {
            // Missing or slow ratings must never block reading the title or requesting it.
            return null;
        }
    }

    private static void AddScores(JsonObject title, JsonObject source, JsonObject response, bool ratings)
    {
        // Seerr's series endpoint is flat. Reject fuzzy title matches and remakes.
        var tv = Text(title["type"]) == "tv";
        var rt = ratings && !tv ? response["rt"] as JsonObject : response;
        var name = Text(rt?["title"]).Trim();
        bool Matches(string field) => name.Equals(Text(source[field]).Trim(), StringComparison.OrdinalIgnoreCase);
        if (rt != null && name.Length > 0 && (Matches(tv ? "name" : "title") || (tv && Matches("originalName"))) &&
            CatalogDate(source[tv ? "firstAirDate" : "releaseDate"]) != null && Number(rt["year"]) == Number(title["year"]))
        {
            if (rt["criticsScore"] is JsonValue score && score.TryGetValue<int>(out var value) && value is >= 0 and <= 100)
            {
                title["criticsScore"] = value;
                if (!tv && value >= 60 && Text(rt["criticsRating"]) == "Certified Fresh") title["certifiedFresh"] = true;
            }
            if (ratings && rt["audienceScore"] is JsonValue audience &&
                audience.TryGetValue<int>(out var percent) && percent is >= 0 and <= 100)
                title["audienceScore"] = percent;
        }

        // IMDb uses a ten-point scale. Its identity is independent of the RT match.
        if (tv || !ratings || response["imdb"] is not JsonObject imdb) return;
        var match = Regex.Match(Text(imdb["url"]), @"\Ahttps://www\.imdb\.com/title/(tt[0-9]{7,10})/?\z");
        if (!match.Success) return;
        var id = match.Groups[1].Value;
        if (source["imdbId"] != null && Text(source["imdbId"]) != id) return;
        if (source["externalIds"] is JsonObject ids && ids["imdbId"] != null && Text(ids["imdbId"]) != id) return;
        if (imdb["criticsScore"] is JsonValue rating && rating.TryGetValue<double>(out var number) && number is > 0 and <= 10)
            title["imdbRating"] = number;
    }

    private async Task AddProfilesAsync(Key key, JsonObject title)
    {
        try
        {
            var options = await ProfilesAsync(key);
            title["defaultProfileId"] = options.DefaultId;
            title["qualityProfiles"] = options.Profiles;
        }
        catch (Exception ex) when (ex is HttpRequestException or OperationCanceledException or JsonException or InvalidOperationException)
        {
            // Keep the title readable. The TV disables the action until it has valid choices.
            title["qualityProfiles"] = new JsonArray();
        }
    }

    // Seerr updates the season list of a linked Sonarr series without changing its quality.
    private static bool LinkedSeries(Key key, JsonObject source) =>
        key.Type == "tv" && Number(source["mediaInfo"]?["externalServiceId"]) > 0;

    private async Task<(int ServerId, int DefaultId, JsonArray Profiles)> ProfilesAsync(Key key)
    {
        var path = key.Type == "movie" ? "/service/radarr" : "/service/sonarr";
        static bool Standard(JsonObject server) =>
            server["isDefault"]?.GetValue<bool>() == true && server["is4k"]?.GetValue<bool>() == false;

        // The TV cannot choose the server, root folder, user or separate 4K instance.
        var server = Objects(await services.SeerrAsync(HttpMethod.Get, path)).Single(Standard);
        var id = server["id"]?.GetValue<int>() ?? -1;
        if (id < 0) throw new InvalidOperationException();
        var data = await services.SeerrAsync(HttpMethod.Get, $"{path}/{id}");
        if (data["server"] is not JsonObject current || current["id"]?.GetValue<int>() != id || !Standard(current))
            throw new InvalidOperationException();
        var active = Number(current["activeProfileId"]);
        var profiles = new JsonArray();
        var seen = new HashSet<int>();
        foreach (var profile in Objects(data["profiles"]))
        {
            var profileId = Number(profile["id"]);
            var name = Text(profile["name"]).Trim();
            if (profileId <= 0 || name.Length == 0 || name.Any(char.IsControl)) continue;
            if (!seen.Add(profileId)) throw new InvalidOperationException();
            profiles.Add(new JsonObject { ["id"] = profileId, ["name"] = name });
        }
        if (!seen.Contains(active)) throw new InvalidOperationException();
        return (id, active, profiles);
    }

    public async Task<JsonObject> RequestAsync(string type, int tmdbId, string? seasons, int? profileId = null)
    {
        var key = ValidateKey(type, tmdbId);
        if (profileId is <= 0) throw new ArgumentException();
        var selected = new HashSet<int>();
        if (type == "tv")
        {
            foreach (var token in (seasons ?? "").Split(','))
            {
                if (!int.TryParse(token, NumberStyles.None, CultureInfo.InvariantCulture, out var number)
                    || number <= 0 || !selected.Add(number))
                    throw new ArgumentException("Select distinct, positive season numbers.");
            }
        }
        else if (!string.IsNullOrEmpty(seasons))
            throw new ArgumentException("Movies have no seasons.");

        await _mutation.WaitAsync();
        try
        {
            var source = await ReadTitleAsync(key);
            var title = Describe(key, source, true);
            if (title["canRequest"]?.GetValue<bool>() != true ||
                !selected.IsSubsetOf(title["availableSeasons"]!.AsArray().Select(Number)))
                throw new InvalidOperationException("This selection is already requested or unavailable.");

            // Older clients omit profileId. Preserve their existing Seerr defaults.
            var body = new JsonObject { ["mediaType"] = type, ["mediaId"] = tmdbId, ["is4k"] = false };
            if (profileId is int selectedProfile)
            {
                if (LinkedSeries(key, source)) throw new InvalidOperationException();
                var options = await ProfilesAsync(key);
                if (!Objects(options.Profiles).Any(p => Number(p["id"]) == selectedProfile))
                    throw new InvalidOperationException("The selected quality profile is no longer available.");
                body["profileId"] = selectedProfile;
                body["serverId"] = options.ServerId;
            }
            if (type == "tv")
                body["seasons"] = SeasonArray(selected);

            var created = await services.SeerrAsync(HttpMethod.Post, "/request", body);
            // Seerr can answer 202 with just a message when no seasons remain.
            if (Number(created["id"]) <= 0)
                throw new InvalidOperationException("Seerr did not create a request.");
            return new JsonObject { ["ok"] = true };
        }
        finally { _mutation.Release(); }
    }

    public async Task<JsonObject> ActAsync(int id, string action)
    {
        if (id <= 0 || action is not ("approve" or "decline" or "cancel"))
            throw new ArgumentException("Invalid request or action.");

        await _mutation.WaitAsync();
        try
        {
            var path = $"/request/{id}";
            var current = await services.SeerrAsync(HttpMethod.Get, path);
            if (Number(current["id"]) != id || (RequestState)Number(current["status"]) != RequestState.Pending)
                throw new InvalidOperationException("Only pending requests can be changed.");

            if (action == "cancel")
                await services.SeerrAsync(HttpMethod.Delete, path);
            else
                await services.SeerrAsync(HttpMethod.Post, $"{path}/{action}");
            return new JsonObject { ["ok"] = true };
        }
        finally { _mutation.Release(); }
    }

    private async Task<JsonObject> ReadTitleAsync(Key key, CancellationToken token = default)
    {
        var result = await services.SeerrAsync(HttpMethod.Get, $"/{key.Type}/{key.Id}?language=en-US", token: token);
        if (result is not JsonObject title || Number(title["id"]) != key.Id)
            throw new InvalidOperationException("Seerr returned an unexpected title.");
        return title;
    }

    private async Task<Metadata> HydrateAsync(Key key)
    {
        try { return ReadMetadata(key, await ReadTitleAsync(key)); }
        catch (Exception ex) when (ex is HttpRequestException or OperationCanceledException or JsonException or InvalidOperationException)
        {
            // A missing TMDB entry must not hide the rest of the queue.
            return (_metadata.GetValueOrDefault(key) ?? ReadMetadata(key, new JsonObject()))
                with { Expires = DateTime.UtcNow.AddMinutes(2) };
        }
    }

    private static string? CatalogDate(JsonNode? value) =>
        DateOnly.TryParseExact(Text(value), "yyyy-MM-dd", CultureInfo.InvariantCulture,
            DateTimeStyles.None, out _) ? Text(value) : null;

    private static Metadata ReadMetadata(Key key, JsonObject result)
    {
        var movie = key.Type == "movie";
        var title = Text(result[movie ? "title" : "name"]);
        if (string.IsNullOrWhiteSpace(title))
            title = $"{(movie ? "Movie" : "Series")} #{key.Id}";
        var date = Text(result[movie ? "releaseDate" : "firstAirDate"]);
        var year = date.Length >= 4 && int.TryParse(date.AsSpan(0, 4), out var y) && y > 0 ? y : (int?)null;
        var seasons = new Dictionary<int, string>();
        if (!movie)
            foreach (var season in Objects(result["seasons"]))
                if (Number(season["seasonNumber"]) is int number and > 0 && CatalogDate(season["airDate"]) is string airDate)
                    seasons.TryAdd(number, airDate);
        return new Metadata(title, year, ImagePath(result["posterPath"]), CatalogDate(result[movie ? "releaseDate" : "firstAirDate"]),
            seasons, DateTime.UtcNow.AddHours(6));
    }

    private static string? ImagePath(JsonNode? node)
    {
        var path = Text(node);
        return path.StartsWith('/') && path.Length is > 1 and <= 200 &&
            path.Skip(1).All(c => char.IsAsciiLetterOrDigit(c) || c is '_' or '-' or '.') &&
            !path.Contains("..", StringComparison.Ordinal) ? path : null;
    }

    private static JsonArray Names(JsonNode? source) =>
        new(Objects(source).Select(o => Text(o["name"])).Where(s => s.Length is > 0 and <= 150)
            .Distinct().Take(8).Select(s => (JsonNode?)JsonValue.Create(s)).ToArray());

    // Only public catalog data crosses this boundary. Do not copy nested service objects.
    private static void AddCatalogInfo(JsonObject item, Key key, JsonObject result, bool details)
    {
        item["backdrop"] = ImagePath(result["backdropPath"]);
        var date = Text(result[key.Type == "movie" ? "releaseDate" : "firstAirDate"]);
        if (DateOnly.TryParseExact(date, "yyyy-MM-dd", CultureInfo.InvariantCulture, DateTimeStyles.None, out _))
            item["releaseDate"] = date;
        if (result["voteAverage"] is JsonValue score && score.TryGetValue<double>(out var rating) && rating is > 0 and <= 10)
            item["rating"] = Math.Round(rating, 1, MidpointRounding.AwayFromZero);
        var text = Text(result["overview"]);
        if (!details && text.Length > 240)
        {
            var end = text.LastIndexOf(' ', 239);
            text = text[..(end < 1 ? (char.IsHighSurrogate(text[238]) ? 238 : 239) : end)] + "…";
        }
        item["overview"] = text;
        item["genres"] = Names(result["genres"]);
        if (result["genreIds"] is JsonArray ids)
            item["genreIds"] = new JsonArray(ids.Select(Number).Where(id => id > 0).Distinct().Take(12)
                .Select(id => (JsonNode?)JsonValue.Create(id)).ToArray());
        if (!details) return;
        var minutes = Number(result["runtime"]);
        if (minutes <= 0 && result["episodeRunTime"] is JsonArray times)
            minutes = times.Select(Number).FirstOrDefault(n => n > 0);
        if (minutes > 0) item["runtime"] = minutes;
        var credits = result["credits"] as JsonObject;
        item["cast"] = Names(credits?["cast"]);
        item["director"] = Objects(credits?["crew"]).Where(o => Text(o["job"]) == "Director")
            .Select(o => Text(o["name"])).FirstOrDefault(n => n.Length is > 0 and <= 150);
        item["tagline"] = Text(result["tagline"]);
    }

    private static JsonObject Describe(Key key, JsonObject result, bool details)
    {
        var info = result["mediaInfo"];
        var state = info == null ? MediaState.Unknown : (MediaState)Number(info["status"]);
        var active = Objects(info?["requests"]).Where(r => r["is4k"]?.GetValue<bool>() != true &&
            (RequestState)Number(r["status"]) is not (RequestState.Declined or RequestState.Completed)).ToList();
        var status = state switch
        {
            MediaState.Pending => "Pending",
            MediaState.Processing => "Processing",
            MediaState.Partial => "Partial",
            MediaState.Available => "Available",
            MediaState.Blocklisted => "Blocked",
            MediaState.Deleted when active.Count == 0 => "Deleted",
            _ when active.Count > 0 => (RequestState)Number(active[0]["status"]) switch
            {
                RequestState.Pending => "Pending",
                RequestState.Failed => "Failed",
                _ => "Processing"
            },
            _ => ""
        };
        var item = Item(key, ReadMetadata(key, result), status);
        AddProgress(item, info);
        var canRequest = state is MediaState.Unknown or MediaState.Deleted && active.Count == 0;
        var available = new JsonArray();
        if (key.Type == "tv" && state is not (MediaState.Available or MediaState.Blocklisted) && Enum.IsDefined(state))
        {
            // Search lacks per-season state. Title and creation always check it.
            var covered = Objects(info?["seasons"])
                .Where(s => (MediaState)Number(s["status"]) is not (MediaState.Unknown or MediaState.Deleted))
                .Select(s => Number(s["seasonNumber"])).Concat(active.SelectMany(SeasonNumbers)).ToHashSet();
            available = SeasonArray(Objects(result["seasons"])
                .Where(s => Number(s["episodeCount"]) > 0 &&
                    DateOnly.TryParseExact(Text(s["airDate"]), "yyyy-MM-dd", CultureInfo.InvariantCulture,
                        DateTimeStyles.None, out var airDate) && airDate <= DateOnly.FromDateTime(DateTime.UtcNow))
                .Select(s => Number(s["seasonNumber"])).Where(n => n > 0 && !covered.Contains(n)));
            canRequest = details ? available.Count > 0 : canRequest || state == MediaState.Partial;
        }
        item["canRequest"] = canRequest;
        AddCatalogInfo(item, key, result, details);
        if (details) item["availableSeasons"] = available;
        if (details && key.Type == "tv")
        {
            // Announced seasons are informational until aired. Never include specials or undated rumors.
            var today = DateOnly.FromDateTime(DateTime.UtcNow);
            var upcoming = new JsonArray();
            foreach (var season in Objects(result["seasons"]).OrderBy(o => Text(o["airDate"])))
            {
                var number = Number(season["seasonNumber"]);
                var date = Text(season["airDate"]);
                if (number <= 0 || !DateOnly.TryParseExact(date, "yyyy-MM-dd", CultureInfo.InvariantCulture,
                    DateTimeStyles.None, out var premiere) || premiere <= today) continue;
                upcoming.Add(new JsonObject { ["number"] = number, ["airDate"] = date });
                if (upcoming.Count >= 12) break;
            }
            item["upcomingSeasons"] = upcoming;
        }
        return item;
    }

    private static JsonObject Item(Key key, Metadata metadata, string status) => new()
    {
        ["tmdbId"] = key.Id, ["type"] = key.Type, ["title"] = metadata.Title,
        ["year"] = metadata.Year, ["poster"] = metadata.Poster, ["status"] = status, ["releaseDate"] = metadata.ReleaseDate
    };

    private static Key ValidateKey(string type, int id) => type is "movie" or "tv" && id > 0
        ? new Key(type, id) : throw new ArgumentException("Invalid media type or TMDB ID.");

    private static int Number(JsonNode? n) => n is JsonValue v && v.TryGetValue<int>(out var value) ? value : 0;
    private static string Text(JsonNode? n) => n is JsonValue v && v.TryGetValue<string>(out var value) ? value : "";
    private static IEnumerable<JsonObject> Objects(JsonNode? n) => n is JsonArray a ? a.OfType<JsonObject>() : [];
    private static IEnumerable<JsonObject> Results(JsonNode page) => page["results"] is JsonArray a
        ? a.OfType<JsonObject>() : throw new InvalidOperationException("Seerr returned an invalid results page.");
    private static IEnumerable<int> SeasonNumbers(JsonObject request) =>
        Objects(request["seasons"]).Select(s => Number(s["seasonNumber"])).Where(n => n > 0);
    private static JsonArray SeasonArray(IEnumerable<int> seasons) =>
        new(seasons.Distinct().Order().Select(n => (JsonNode?)JsonValue.Create(n)).ToArray());
}
