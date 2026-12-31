package com.djt.jukeanator_engine.domain.videokaraoke;

import static org.assertj.core.api.Assertions.assertThat;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class MediaFilenameParserTest {

  @ParameterizedTest
  @CsvSource(delimiter = '|', textBlock = """
      SC2002-04 - Patsy Cline - Crazy.zip                   | 4  | Patsy Cline   | Crazy
      SC2421-01 - Cassidy, Eva - Over The Rainbow.zip       | 1  | Eva Cassidy   | Over The Rainbow
      SC7508-04 - Supremes, The - Baby Love.zip             | 4  | The Supremes  | Baby Love
      SC2002-01 - Blue Moon Of Kentucky.zip                 | 1  | Unknown       | Blue Moon Of Kentucky
      SC7211_10 - Crazy (You Drive Me) - Spears, Britney.zip | 10 | Britney Spears | Crazy (You Drive Me)
      SC7215_04 - Louie, Louie - Kingsmen, The.zip          | 4  | The Kingsmen  | Louie, Louie
      01 - Alan Jackson - Little Bitty.zip                  | 1  | Alan Jackson  | Little Bitty
      Linda Ronstadt-03-You're No Good.mpg                  | 3  | Linda Ronstadt | You're No Good
      Cher  Baby Don't Go.mp3                               |    | Cher          | Baby Don't Go
      """, quoteCharacter = '"')
  void karaoke(String filename, Integer track, String artist, String title) {
    assertThat(MediaFilenameParser.parseKaraoke(filename))
        .isEqualTo(new ParsedMediaName(track, artist, title));
  }

  @ParameterizedTest
  @CsvSource(delimiter = '|', textBlock = """
      Toto - Africa.mkv                               |    | Toto          | Africa
      MTV MUSIC - Toto - Africa.mp4                   |    | Toto          | Africa
      Gravity Kills ~ Guilty 1995 HD.mkv              |    | Gravity Kills | Guilty 1995 HD
      Robert Palmer- Simply Irresistible.mkv          |    | Robert Palmer | Simply Irresistible
      Aerosmith-02-Dude (Looks Like A Lady).wmv       | 2  | Aerosmith     | Dude (Looks Like A Lady)
      Sweet Home Alabama.mkv                          |    | Unknown       | Sweet Home Alabama
      """, quoteCharacter = '"')
  void video(String filename, Integer track, String artist, String title) {
    assertThat(MediaFilenameParser.parseVideo(filename))
        .isEqualTo(new ParsedMediaName(track, artist, title));
  }

  @ParameterizedTest
  @CsvSource(delimiter = '|', textBlock = """
      Earth, Wind & Fire                    | Earth, Wind & Fire
      Earth, Wind And Fire                  | Earth, Wind & Fire
      Crosby, Stills, Nash, & Young         | Crosby, Stills, Nash & Young
      Peter, Paul & Mary                    | Peter, Paul & Mary
      10,000 Maniacs                        | 10,000 Maniacs
      Jennings, Waylon & Nelson, Willie     | Waylon Jennings & Willie Nelson
      Judd, Naomi & Wynonna                 | Naomi Judd & Wynonna
      Dion & Belmonts, The                  | Dion & The Belmonts
      James, Rick, & Teena Marie            | Rick James & Teena Marie
      Connick, Harry Jr.                    | Harry Connick Jr.
      Miller, Steve, Band                   | Steve Miller Band
      Brooks & Dunn                         | Brooks & Dunn
      """)
  void lastNameFirst(String inFile, String shown) {
    assertThat(MediaFilenameParser.flipLastNameFirst(inFile)).isEqualTo(shown);
  }

  @Test
  void aVideoArtistIsNeverFlipped() {
    assertThat(MediaFilenameParser.parseVideo("Tyler, The Creator - Yonkers.mp4").artistName())
        .isEqualTo("Tyler, The Creator");
  }
}
