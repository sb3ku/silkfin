using MediaBrowser.Common.Configuration;
using MediaBrowser.Common.Plugins;
using MediaBrowser.Model.Serialization;

namespace Silkfin.Seerr;

public sealed class Plugin(IApplicationPaths paths, IXmlSerializer serializer)
    : BasePlugin<MediaBrowser.Model.Plugins.BasePluginConfiguration>(paths, serializer)
{
    public override string Name => "Silkfin Seerr";
    public override string Description => "Optional Seerr catalog and request management for Silkfin";
    public override Guid Id => Guid.Parse("115e752f-e36e-4439-8c3d-b8c0db827633");
}
