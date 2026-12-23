package pt.isep.labdsof.authusers.adapters.out.random;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class RandomFriendCodesTest {

  @Test
  @DisplayName("US-61 D2 a code has 22 base64url characters and none repeats")
  void aCodeHas22Base64UrlCharactersAndNoneRepeats() {
    var codes = new RandomFriendCodes();

    var drawn = Stream.generate(codes::next).limit(1000).toList();

    assertThat(drawn).allMatch(code -> code.matches("^[A-Za-z0-9_-]{22}$")).doesNotHaveDuplicates();
  }
}
