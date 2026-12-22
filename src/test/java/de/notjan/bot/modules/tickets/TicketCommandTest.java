package de.notjan.bot.modules.tickets;

import de.notjan.bot.modules.tickets.TicketRepository.Stats;
import de.notjan.bot.modules.tickets.TicketRepository.SupporterStats;
import net.dv8tion.jda.api.entities.MessageEmbed;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TicketCommandTest {

    @Test
    void commandIsValid() {
        assertEquals(14, new TicketCommand(null, null, null).data().getSubcommands().size());
    }

    @Test
    void statisticsShowRatings() {
        Stats stats = new Stats(1, 2, 3, 4, null, null, 4.5, 2, null, 0, List.of(), List.of(new SupporterStats(7, 1, 2, 3, 5, 1)), List.of());
        MessageEmbed embed = TicketCommand.statistics(stats, 30);
        assertEquals("4,5 von 5 (2)", embed.getFields().get(6).getValue());
        assertEquals("👥 Team (letzte 30 Tage)", embed.getFields().get(7).getName());
        assertTrue(embed.getFields().get(7).getValue().startsWith("<@7>"));
    }

    @Test
    void statisticsWithoutTickets() {
        Stats stats = new Stats(0, 0, 0, 0, null, null, null, 0, null, 0, List.of(), List.of(), List.of());
        assertTrue(TicketCommand.statistics(stats, 0).getFields().isEmpty());
    }

    @Test
    void emptyTicketList() {
        assertEquals("Gerade ist kein Ticket offen.", TicketCommand.openTickets(List.of()));
    }
}
