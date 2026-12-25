package klism.dev.soulsnatchengine;

import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BookMeta;

import static net.kyori.adventure.text.Component.text;

final class PlayerGuide {
    static ItemStack create() {
        ItemStack book = ItemStack.of(Material.WRITTEN_BOOK);
        book.editMeta(BookMeta.class, meta -> {
            meta.title(text("SOULSNATCH Guide"));
            meta.author(text("SOULSNATCH"));
            meta.pages(
                    text("/kit grind - Receive maxed grinding tools and 80 levels\n\n"
                            + "/touls - View the TOULs\n\n"
                            + "/bouls - View the BOULs\n\n"
                            + "/soulstats <player> - View stats"),
                    text("ARTIFACTS - Check pinned document in discord for Artifact list\n\n"
                            + "Have fun")
            );
        });
        return book;
    }
}
