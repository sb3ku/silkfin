using System.Globalization;
using System.Text;
using System.Text.Json.Nodes;
using System.Text.RegularExpressions;

namespace Silkfin.Seerr;

internal static class ImdbRatings
{
    private const int MaxIds = 64;
    private const int MaxBytes = 4 * 1024 * 1024;

    private static bool ValidId(string id) => Regex.IsMatch(id, @"\Att[0-9]{7,10}\z");

    public static async Task<JsonObject> QueryAsync(string ids, CancellationToken token = default)
    {
        if (string.IsNullOrEmpty(ids) || ids.Length > MaxIds * 13 - 1) throw new ArgumentException();
        var requested = new HashSet<string>(StringComparer.Ordinal);
        foreach (var id in ids.Split(','))
            if (!ValidId(id) || !requested.Add(id) || requested.Count > MaxIds) throw new ArgumentException();
        return new JsonObject { ["scores"] = await ReadAsync(requested, token) };
    }

    public static async Task<double?> ScoreAsync(string id, CancellationToken token)
    {
        if (!ValidId(id)) return null;
        return (await ReadAsync([id], token))[id]?.GetValue<double>();
    }

    // Only the server operator can choose the prefiltered TSV. Never fetch data or accept a path over HTTP.
    private static async Task<JsonObject> ReadAsync(HashSet<string> requested, CancellationToken token)
    {
        var path = Environment.GetEnvironmentVariable("SILKFIN_IMDB_RATINGS");
        if (string.IsNullOrEmpty(path) || !Path.IsPathFullyQualified(path)) return new JsonObject();
        try
        {
            using var file = File.OpenRead(path);
            var length = file.CanSeek ? file.Length : 0;
            if (length is <= 0 or > MaxBytes) return new JsonObject();
            var bytes = new byte[length];
            await file.ReadExactlyAsync(bytes, token);
            var scores = new JsonObject();
            using var reader = new StringReader(Encoding.UTF8.GetString(bytes));
            while (reader.ReadLine() is string line)
            {
                var tab = line.IndexOf('\t');
                if (tab is < 9 or > 12 || !requested.Contains(line[..tab])) continue;
                if (double.TryParse(line.AsSpan(tab + 1), NumberStyles.AllowDecimalPoint,
                        CultureInfo.InvariantCulture, out var score) && score is > 0 and <= 10)
                    scores[line[..tab]] = score;
            }
            return scores;
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException or NotSupportedException or ArgumentException)
        {
            return new JsonObject();
        }
    }
}
