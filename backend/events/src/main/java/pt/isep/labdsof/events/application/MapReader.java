package pt.isep.labdsof.events.application;

import java.nio.file.Path;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.isep.labdsof.events.domain.VenueMapVersion;

@Service
public class MapReader {

  private final EventReader events;
  private final VenueMaps maps;
  private final MapFiles files;

  MapReader(EventReader events, VenueMaps maps, MapFiles files) {
    this.events = events;
    this.maps = maps;
    this.files = files;
  }

  @Transactional(readOnly = true)
  public VenueMapVersion current(UUID user, UUID event) {
    events.of(user, event);
    var version = maps.current(event).orElseThrow(EventNotFoundException::new);
    return version.with(maps.livePointsOf(event, version.version()))
        .withReferencePoints(maps.referencePointsOf(event, version.version()));
  }

  @Transactional(readOnly = true)
  public Path image(UUID user, UUID event, int version, boolean preview) {
    events.of(user, event);
    var file = maps.imageName(event, version).orElseThrow(EventNotFoundException::new);
    var full = files.find(file).orElseThrow(EventNotFoundException::new);
    return preview ? files.find(MapFiles.previewOf(file)).orElse(full) : full;
  }
}
