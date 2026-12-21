package nl.adg.qwixx.web;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Sends requests all at once, the way fast clicks do: every request is on its way before the first
 * answer comes back, so the server handles them side by side.
 */
final class SimultaneousRequests {

    private static final HttpClient CLIENT =
            HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();

    private final String baseUrl;

    SimultaneousRequests(int port) {
        this.baseUrl = "http://localhost:" + port;
    }

    HttpRequest post(String path, String json) {
        return HttpRequest.newBuilder(URI.create(baseUrl + path))
                .header("Content-Type", "application/json")
                .POST(BodyPublishers.ofString(json))
                .build();
    }

    HttpRequest get(String path) {
        return HttpRequest.newBuilder(URI.create(baseUrl + path)).build();
    }

    HttpRequest delete(String path) {
        return HttpRequest.newBuilder(URI.create(baseUrl + path)).DELETE().build();
    }

    /** Sends every request at once; their statuses, in the same order. */
    List<Integer> sendAll(List<HttpRequest> requests) {
        openConnections(requests.size());
        return statuses(requests);
    }

    /**
     * Opening a connection takes longer than handling a request, so requests that each still had to
     * connect would arrive one after another. A harmless request per copy first leaves that many
     * connections open for the real requests to go out on side by side.
     */
    private void openConnections(int count) {
        HttpRequest listGames = HttpRequest.newBuilder(URI.create(baseUrl + "/games")).build();
        statuses(Collections.nCopies(count, listGames));
    }

    private static List<Integer> statuses(List<HttpRequest> requests) {
        List<CompletableFuture<HttpResponse<Void>>> sent = requests.stream()
                .map(request -> CLIENT.sendAsync(request, BodyHandlers.discarding()))
                .toList();
        return sent.stream().map(response -> response.join().statusCode()).toList();
    }
}
