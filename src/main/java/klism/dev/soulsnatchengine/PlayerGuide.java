package klism.dev.soulsnatchengine;

import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BookMeta;

import static net.kyori.adventure.text.Component.text;
import static net.kyori.adventure.text.format.NamedTextColor.*;
import static net.kyori.adventure.text.format.TextDecoration.*;

final class PlayerGuide {
    private record Entry(String link, String title, String body) {}

    private static final List<Entry> SECTIONS = List.of(
            new Entry("Player commands", "Player commands",
                    "/touls\nTop 10 balances\n\n/bouls\nBottom 3\n/soulstats [player]\nView player stats\n\n/bookofdeath\nBrowse past kills."),
            new Entry("Claim a kit", "Kits",
                    "/kit lists kits.\n/kit sotw\nGear and guide\n9,999 hours\n\n/kit grind\nHourly XP + tools\n\n/kit lock\nBarrel + skull, 120h"),
            new Entry("Locks and Touls", "Locks and Touls",
                    "Sneak-right-click an empty barrel with a wither skeleton skull to lock it. /locks lists yours.\n\n/kit toul\nClaim if you became a Toul with full bags."),
            new Entry("Carry an urn", "Urn delivery",
                    "Right-click an urn. Stand at its listed coordinates to deliver it.\n\nYellow = distance. -1m = no shrine here.\n\nSwap hands, die or quit to drop it."),
            new Entry("Urn rewards", "Urn rewards",
                    "Soul urn\nGet listed souls.\n\nGear urn\nListed souls plus 4-6 enchanted items.\n\nArtifact urn\nRandom artifact. Drills come in 3-5.")
    );

    private static final List<Entry> ARTIFACTS = List.of(
            new Entry("Charm", "Arrow Deflect Charm",
                    "Carry these shears to absorb 80% of incoming arrows.\n\nEach block costs 1 durability. Odds do not stack."),
            new Entry("Shield", "Attaxolotl's Shield",
                    "Raise this shield to block from any direction.\n\nBlock a rear hit and the shield works like a normal shield for 1 second."),
            new Entry("Certificate", "Certificate of Blessing",
                    "With dye on your cursor, left-click gear in your inventory.\n\nKeep it through one death. One blessing per item."),
            new Entry("Drill", "Drill",
                    "Right-click to set depth from 0 to 64. Drop the flint to dig down where it lands.\n\nTrade at 0. Digging costs 1 Drill. Locked barrels and bedrock stop it."),
            new Entry("For Shovelry!", "For Shovelry!",
                    "This shovel hits like a Sharpness V diamond sword.\n\nSneak and swap hands to clear water, lava and webs in a 5x5x5 cube around your feet.\n\n3 minute cooldown."),
            new Entry("Jane!", "Jane!",
                    "Fire this crossbow to leave a lava trail. Every shot that deals damage hits again 1 second later for the same amount.\n\nThe second hit needs no extra arrow."),
            new Entry("Juniper's Axe", "Juniper's Axe",
                    "Every fifth critical hit you land on a player with this axe stuns them for 1 second.\n\nTheir view locks and they get Slowness X."),
            new Entry("Renion Ring", "Renion Ring",
                    "Sneak and swap hands to vanish for 5 seconds, including your armor and held items. You are PACIFIED for those 5 seconds.\n\n2 minute cooldown."),
            new Entry("Combo Sword", "Selettolen's Combo Sword",
                    "Keep hitting the same player. Hit 3 and later hits are critical.\n\nA miss, shield block, new target or getting hit breaks the combo. Start again right away."),
            new Entry("Vincent's Sword", "Vincent's Sword",
                    "Hold the sword, sneak and swap hands.\n\nFor 15s, attack 15% faster and crit every other hit. Offhand locked. No blocking.\n\n2 minute cooldown.")
    );

    static ItemStack create() {
        ItemStack book = ItemStack.of(Material.WRITTEN_BOOK);
        book.editMeta(BookMeta.class, meta -> {
            meta.title(text("SoulSnatch Guide"));
            meta.author(text("SoulSnatch"));
            var pages = new ArrayList<Component>();
            int index = SECTIONS.size() + 2;
            pages.add(contents("SoulSnatch", SECTIONS, 1).append(link("Artifacts", index)));
            addEntries(pages, SECTIONS, 1);
            pages.add(contents("Artifacts", ARTIFACTS, index).append(link("Main menu", 1)));
            addEntries(pages, ARTIFACTS, index);
            meta.pages(pages);
        });
        return book;
    }

    private static Component contents(String title, List<Entry> entries, int page) {
        Component menu = text(title, DARK_RED, BOLD).appendNewline().appendNewline();
        for (Entry entry : entries) menu = menu.append(link(entry.link(), ++page)).appendNewline();
        return menu;
    }

    private static void addEntries(List<Component> pages, List<Entry> entries, int menu) {
        for (Entry entry : entries) {
            pages.add(Component.empty().append(text(entry.title(), DARK_RED, BOLD))
                    .appendNewline().append(text(entry.body(), BLACK))
                    .appendNewline().append(link("Back to index", menu)));
        }
    }

    private static Component link(String label, int page) {
        return text(label, DARK_BLUE, UNDERLINED).decoration(BOLD, false).clickEvent(ClickEvent.changePage(page));
    }
}
