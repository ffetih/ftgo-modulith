package io.github.ffetih.ftgo.tracking;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TrackingStreamsTests {

  private final TrackingRepository repository = mock();

  private final TrackingStreams streams = new TrackingStreams(repository);

  @Test
  void forgetsAStreamThatNobodyGets() {
    var noDatabase = new IllegalStateException("no database");
    when(repository.find(1)).thenThrow(noDatabase);

    assertThatThrownBy(() -> streams.open(1)).isSameAs(noDatabase);
    streams.refresh(1);

    verify(repository, times(1)).find(1);
  }

}
