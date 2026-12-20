package app.unichat.api;

/** A GIF search provider the person can turn on with their own free key: its id, name and where to get the key. */
public record GifProviderInfo(String id, String name, String keyUrl) {}
