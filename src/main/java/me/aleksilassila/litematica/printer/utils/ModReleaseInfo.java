package me.aleksilassila.litematica.printer.utils;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import me.aleksilassila.litematica.printer.Reference;
import me.aleksilassila.litematica.printer.config.Configs;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.SemanticVersion;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.VersionParsingException;
import net.fabricmc.loader.api.metadata.ModMetadata;
import net.minecraft.network.chat.ClickEvent;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Optional;
import java.util.regex.Pattern;

public final class ModReleaseInfo {
    private static final Pattern GITHUB_REPO = Pattern.compile("[a-zA-Z0-9][a-zA-Z0-9-]*/[a-zA-Z0-9_.-]+");
    private static final Pattern RELEASE_VERSION = Pattern.compile(
            "[vV]?(0|[1-9][0-9]*)[.](0|[1-9][0-9]*)[.](0|[1-9][0-9]*)(?:[+][0-9A-Za-z-]+(?:[.][0-9A-Za-z-]+)*)?");
    private static final Optional<ModMetadata> METADATA = FabricLoader.getInstance()
            .getModContainer(Reference.FABRIC_MOD_ID).map(container -> container.getMetadata());
    private static String checkedRepository = "";

    private ModReleaseInfo() {
    }

    public static String versionName() {
        return METADATA.map(ModMetadata::getVersion).map(Version::getFriendlyString).orElse("");
    }

    public static void checkWhenReady() {
        if (!Configs.Core.UPDATE_CHECK.getBooleanValue()) {
            checkedRepository = "";
            return;
        }
        var client = Reference.MINECRAFT;
        //#if MC >= 260200
        //$$ if (client.gui.screen() != null) {
        //#else
        if (client.screen != null) {
        //#endif
            return;
        }
        String repository = Configs.Core.UPDATE_REPOSITORY.getStringValue().trim();
        if (repository.equals(checkedRepository) || !GITHUB_REPO.matcher(repository).matches()
                || !RELEASE_VERSION.matcher(versionName()).matches()) {
            return;
        }
        checkedRepository = repository;

        HttpRequest request = HttpRequest.newBuilder(URI.create("https://api.github.com/repos/" + repository + "/releases/latest"))
                .timeout(Duration.ofSeconds(6))
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "Litematica-Printer-ZzYoK")
                .build();
        Http.client.sendAsync(request, HttpResponse.BodyHandlers.ofString())
                .thenAccept(response -> {
                    if (response.statusCode() == 200) {
                        JsonObject release = JsonParser.parseString(response.body()).getAsJsonObject();
                        String tag = release.get("tag_name").getAsString();
                        if (isNewer(tag)) {
                            client.execute(() -> notifyOnClient(repository, tag));
                        }
                    }
                }).exceptionally(error -> {
                    Reference.LOGGER.debug("Could not check Litematica Printer releases", error);
                    return null;
                });
    }

    private static boolean isNewer(String tag) {
        if (!RELEASE_VERSION.matcher(tag).matches()) {
            return false;
        }
        try {
            String remote = tag.startsWith("v") || tag.startsWith("V") ? tag.substring(1) : tag;
            return SemanticVersion.parse(remote).compareTo(SemanticVersion.parse(versionName())) > 0;
        } catch (VersionParsingException ex) {
            return false;
        }
    }

    private static void notifyOnClient(String repository, String tag) {
        if (Reference.MINECRAFT.level == null || !Configs.Core.UPDATE_CHECK.getBooleanValue()
                || !repository.equals(Configs.Core.UPDATE_REPOSITORY.getStringValue().trim())) {
            return;
        }
        var message = MessageUtils.translatable("litematica_printer.update.available", versionName(), tag);
        var releases = URI.create("https://github.com/" + repository + "/releases");
        //#if MC >= 12111
        message.withStyle(style -> style.withUnderlined(true).withClickEvent(new ClickEvent.OpenUrl(releases)));
        //#else
        //$$ message.withStyle(style -> style.withUnderlined(true)
        //$$         .withClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, releases.toString())));
        //#endif
        MessageUtils.addMessage(message);
    }

    private static final class Http {
        private static final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build();
    }
}
