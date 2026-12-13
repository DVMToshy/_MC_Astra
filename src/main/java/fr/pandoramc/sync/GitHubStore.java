package fr.pandoramc.sync;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * Petit client de l'API GitHub : lit et écrit les fichiers de stations/PNJ
 * dans le dossier {@value #DIR} d'une branche du dépôt.
 * Toutes les méthodes sont bloquantes : à appeler hors du fil du serveur.
 */
final class GitHubStore {
    static final String DIR = "game-data";
    private static final String API = "https://api.github.com/repos/";

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final String token;
    private final String repo;
    private final String branch;

    GitHubStore(String token, String repo, String branch) {
        this.token = token;
        this.repo = repo;
        this.branch = branch;
    }

    String branch() {
        return branch;
    }

    static final class GitHubException extends IOException {
        final int status;

        GitHubException(int status, String message) {
            super("GitHub " + status + " : " + message);
            this.status = status;
        }
    }

    /** Envoie une requête ; renvoie null pour un 404. */
    private JsonElement request(String method, String path, JsonObject body) throws IOException, InterruptedException {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(API + repo + (path.isEmpty() ? "" : "/" + path)))
                .timeout(Duration.ofSeconds(20))
                .header("Accept", "application/vnd.github+json")
                .header("Authorization", "Bearer " + token)
                .header("X-GitHub-Api-Version", "2022-11-28")
                .header("User-Agent", "PandoraMC-Sync");
        if (body != null) {
            builder.header("Content-Type", "application/json")
                    .method(method, HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8));
        } else {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        }
        HttpResponse<String> response = http.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        int status = response.statusCode();
        if (status == 404) return null;
        if (status < 200 || status >= 300) {
            String message = response.body();
            try {
                message = JsonParser.parseString(message).getAsJsonObject().get("message").getAsString();
            } catch (Exception ignored) {
                // message brut
            }
            throw new GitHubException(status, message);
        }
        String text = response.body();
        return text == null || text.isBlank() ? new JsonObject() : JsonParser.parseString(text);
    }

    /** Crée la branche de données à partir de la branche par défaut si elle n'existe pas. */
    void ensureBranch() throws IOException, InterruptedException {
        if (request("GET", "git/ref/heads/" + branch, null) != null) return;
        JsonElement repoInfo = request("GET", "", null);
        if (repoInfo == null) throw new GitHubException(404, "dépôt " + repo + " introuvable");
        String base = repoInfo.getAsJsonObject().get("default_branch").getAsString();
        JsonElement ref = request("GET", "git/ref/heads/" + base, null);
        if (ref == null) throw new GitHubException(404, "branche " + base + " introuvable");
        JsonObject body = new JsonObject();
        body.addProperty("ref", "refs/heads/" + branch);
        body.addProperty("sha", ref.getAsJsonObject().getAsJsonObject("object").get("sha").getAsString());
        request("POST", "git/refs", body);
    }

    /** Fichiers .json du dossier : nom → sha. */
    Map<String, String> list() throws IOException, InterruptedException {
        Map<String, String> files = new HashMap<>();
        JsonElement listing = request("GET", "contents/" + DIR + "?ref=" + branch, null);
        if (listing instanceof JsonArray array) {
            for (JsonElement element : array) {
                JsonObject file = element.getAsJsonObject();
                String name = file.get("name").getAsString();
                if (name.endsWith(".json")) files.put(name, file.get("sha").getAsString());
            }
        }
        return files;
    }

    record File(String sha, String text) {}

    File get(String name) throws IOException, InterruptedException {
        JsonElement element = request("GET", "contents/" + DIR + "/" + name + "?ref=" + branch, null);
        if (element == null) return null;
        JsonObject file = element.getAsJsonObject();
        String text = new String(Base64.getMimeDecoder().decode(file.get("content").getAsString()), StandardCharsets.UTF_8);
        return new File(file.get("sha").getAsString(), text);
    }

    /** Crée ou remplace un fichier ; renvoie son nouveau sha. */
    String put(String name, String text, String sha, String message) throws IOException, InterruptedException {
        JsonObject body = new JsonObject();
        body.addProperty("message", message);
        body.addProperty("branch", branch);
        body.addProperty("content", Base64.getEncoder().encodeToString(text.getBytes(StandardCharsets.UTF_8)));
        if (sha != null && !sha.isEmpty()) body.addProperty("sha", sha);
        JsonElement result = request("PUT", "contents/" + DIR + "/" + name, body);
        return result.getAsJsonObject().getAsJsonObject("content").get("sha").getAsString();
    }

    void delete(String name, String sha, String message) throws IOException, InterruptedException {
        JsonObject body = new JsonObject();
        body.addProperty("message", message);
        body.addProperty("branch", branch);
        body.addProperty("sha", sha);
        request("DELETE", "contents/" + DIR + "/" + name, body);
    }
}
