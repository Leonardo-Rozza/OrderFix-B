package com.leonardorozza.mvgrreparacionesbackend.photos;

import com.leonardorozza.mvgrreparacionesbackend.config.security.AuthenticatedUserPrincipal;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import static com.leonardorozza.mvgrreparacionesbackend.photos.PrivatePhotoDtos.*;

public interface PrivatePhotoService extends AutoCloseable {
    Requirements requirements(AuthenticatedUserPrincipal principal, long repair);
    Result<Intention> create(AuthenticatedUserPrincipal principal, long repair, String key, Create input);
    Intention intention(AuthenticatedUserPrincipal principal, long repair, UUID id);
    Intention upload(AuthenticatedUserPrincipal principal, long repair, UUID id, String mime, byte[] content);
    Result<Photo> finish(AuthenticatedUserPrincipal principal, long repair, UUID id);
    List<Photo> photos(AuthenticatedUserPrincipal principal, long repair);
    Content content(AuthenticatedUserPrincipal principal, long repair, UUID id);
    void delete(AuthenticatedUserPrincipal principal, long repair, UUID id);
    int cleanup();
    /** When the next cleanup pass is due, according to the stored photos; empty when none will ever be needed. */
    Optional<Duration> nextCleanupIn();
    /** Registers who is told that a cleanup pass is needed within the given delay. */
    void onCleanupNeeded(Consumer<Duration> planner);
    @Override void close();
}
