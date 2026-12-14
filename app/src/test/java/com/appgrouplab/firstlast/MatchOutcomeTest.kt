package com.appgrouplab.firstlast

import com.appgrouplab.firstlast.model.Game
import com.appgrouplab.firstlast.model.MatchOutcome
import com.appgrouplab.firstlast.model.Score
import com.appgrouplab.firstlast.model.TeamEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MatchOutcomeTest {

    private fun game(homePos: Int, awayPos: Int, score: Score?) =
        Game(home = TeamEntry(pos = homePos), away = TeamEntry(pos = awayPos), score = score)

    @Test fun `sin marcador no hay resultado`() =
        assertNull(MatchOutcome.of(game(1, 20, null)))

    @Test fun `gana el de abajo de local es sorpresa`() =
        assertEquals(MatchOutcome.UPSET, MatchOutcome.of(game(19, 2, Score(2, 1))))

    @Test fun `gana el de abajo de visita es sorpresa`() =
        assertEquals(MatchOutcome.UPSET, MatchOutcome.of(game(1, 20, Score(0, 1))))

    @Test fun `empate es resistio`() =
        assertEquals(MatchOutcome.HELD, MatchOutcome.of(game(3, 18, Score(1, 1))))

    @Test fun `gana el de arriba de visita es lo esperado`() =
        assertEquals(MatchOutcome.EXPECTED, MatchOutcome.of(game(20, 1, Score(0, 3))))
}
