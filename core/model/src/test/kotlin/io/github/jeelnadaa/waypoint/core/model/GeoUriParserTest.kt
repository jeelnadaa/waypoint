package io.github.jeelnadaa.waypoint.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class GeoUriParserTest {
    @Test fun parsesPointsLabelsQueriesAndNavigationUris() {
        assertThat(GeoUriParser.parse("geo:28.6139,77.2090"))
            .isEqualTo(GeoTarget.Point(GeoPoint(28.6139, 77.2090), null))

        assertThat(GeoUriParser.parse("geo:28.6139,77.2090?z=16"))
            .isEqualTo(GeoTarget.Point(GeoPoint(28.6139, 77.2090), null))

        assertThat(GeoUriParser.parse("geo:0,0?q=28.6129,77.2295(India+Gate)"))
            .isEqualTo(GeoTarget.Point(GeoPoint(28.6129, 77.2295), "India Gate"))

        assertThat(GeoUriParser.parse("geo:0,0?q=Connaught+Place%2C+Delhi"))
            .isEqualTo(GeoTarget.Query("Connaught Place, Delhi"))

        assertThat(GeoUriParser.parse("google.navigation:q=28.5355,77.3910"))
            .isEqualTo(GeoTarget.Point(GeoPoint(28.5355, 77.3910), null))

        assertThat(GeoUriParser.parse("google.navigation:q=Mumbai+Airport"))
            .isEqualTo(GeoTarget.Query("Mumbai Airport"))
    }

    @Test fun rejectsInvalidUrisAndCoordinates() {
        assertThat(GeoUriParser.parse(null)).isNull()
        assertThat(GeoUriParser.parse("")).isNull()
        assertThat(GeoUriParser.parse("https://example.com")).isNull()
        assertThat(GeoUriParser.parse("geo:999,200")).isNull()
        assertThat(GeoUriParser.parse("geo:0,0")).isNull()
    }
}
