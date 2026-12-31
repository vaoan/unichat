package app.unichat.service;

/**
 * What the person chose with a bridge's service that the cloud carries to their other computers besides each chat's
 * flags: which Discord servers come in ({@link SyncedServers}) and the chats they deleted or left ({@link LeftChats}).
 * The core's own wiring between the cloud and the service ({@code app.CloudKept}), never on a window's role.
 */
public interface KeptChoices {
    /** The Discord servers turned on or off here, and those to turn so at this bridge. */
    SyncedServers discordServers();

    /** The chats deleted or left here, and those to leave here. */
    LeftChats leftChats();
}
