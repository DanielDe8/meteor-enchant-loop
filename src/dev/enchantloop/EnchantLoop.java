package dev.enchantloop;

import meteordevelopment.meteorclient.events.game.GameLeftEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.modules.Categories;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.EnchantmentTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.Set;

public final class EnchantLoop extends Module {
    public enum Match { Any, All }
    private final SettingGroup general = settings.getDefaultGroup();
    private final Setting<Set<ResourceKey<Enchantment>>> targets = general.add(
        new EnchantmentListSetting.Builder().name("enchantments")
            .description("Save one list. Each run uses only enchantments the table can give this item.").build());
    private final Setting<Match> mode = general.add(new EnumSetting.Builder<Match>()
        .name("match").description("All requires every selected enchantment available for this item at the table.")
        .defaultValue(Match.Any).build());
    private final Setting<Integer> minimum = general.add(new IntSetting.Builder()
        .name("minimum-level").description("Minimum for each enchantment, capped at its own maximum.")
        .defaultValue(1).range(1, 255).sliderRange(1, 5).build());
    private final Setting<Integer> limit = general.add(new IntSetting.Builder()
        .name("reroll-limit").description("Stop after this many misses. Zero allows unlimited rerolls.")
        .defaultValue(0).range(0, 10000).sliderRange(0, 64).build());
    private final Setting<Integer> delay = general.add(new IntSetting.Builder()
        .name("action-delay").description("Ticks between actions. Increase for slow servers.")
        .defaultValue(4).range(2, 40).sliderRange(2, 20).build());

    private final Setting<Boolean> autoWalk = general.add(new BoolSetting.Builder()
        .name("auto-walk").description("Walk to out-of-reach stations. Move manually to cancel.")
        .defaultValue(true).build());
    private final Setting<Integer> searchRange = general.add(new IntSetting.Builder()
        .name("search-range").description("How far to look for a workstation on each trip, in blocks.")
        .defaultValue(24).range(6, 48).sliderRange(6, 48).visible(autoWalk::get).build());
    private final StationWalk walk = new StationWalk(mc);

    private enum Step { Start, Table, OpenTable, Read, Result, Grind, OpenGrind, Output, Paused }
    private Step step;
    private AbstractContainerMenu owned;
    private ItemStack clean, rolled;
    private Planner.Targets<ResourceKey<Enchantment>> runTargets;
    private boolean all, buyingTarget;
    private int min, slot, wait, age, misses, neededXp;
    private BlockPos station;
    private String previousOffers;

    public EnchantLoop() {
        super(Categories.Player, "enchant-loop", "Enchant and grind the selected hotbar item until it matches.");
    }

    // Never start spending levels automatically when a saved config is loaded.
    @Override public CompoundTag toTag() {
        CompoundTag tag = super.toTag();
        if (tag != null) tag.putBoolean("active", false);
        return tag;
    }

    @Override public void onActivate() {
        owned = null;
        misses = 0;
        go(Step.Start);
    }

    @Override public void onDeactivate() {
        walk.release();
        if (mc.player != null && owned != null && mc.player.containerMenu == owned
            && owned.getCarried().isEmpty()) mc.player.closeContainer();
        owned = null;
        step = null;
    }

    @EventHandler private void leave(GameLeftEvent event) { disable(); }
    @Override public String getInfoString() {
        if (step == null) return null;
        if (walk.active()) return step == Step.Table ? "Walking to table" : "Walking to grindstone";
        return step == Step.Paused ? "Need level " + neededXp : step + " · " + misses;
    }

    private void go(Step s) {
        walk.release();
        step = s;
        age = 0;
        wait = delay.get();
        previousOffers = null;
    }

    private void stop(String reason) {
        warning("%s", reason);
        disable();
    }

    private Registry<Enchantment> registry() {
        return mc.level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
    }
    private ItemStack hand() { return mc.player.getInventory().getItem(slot); }
    private int xp() { return mc.player.hasInfiniteMaterials() ? Integer.MAX_VALUE : mc.player.experienceLevel; }
    private boolean levelOk(Enchantment e, int level) { return level >= Math.min(min, e.getMaxLevel()); }
    private boolean matches(ItemStack stack) {
        var actual = EnchantmentHelper.getEnchantmentsForCrafting(stack);
        int count = 0;
        for (var entry : actual.keySet()) {
            if (runTargets.eligible().stream().anyMatch(entry::is) && levelOk(entry.value(), actual.getLevel(entry))) count++;
        }
        return runTargets.keep(count, all);
    }

    private void start() {
        slot = mc.player.getInventory().getSelectedSlot();
        clean = hand().copy();
        if (clean.getCount() != 1 || !clean.isEnchantable()
            || !EnchantmentHelper.getEnchantmentsForCrafting(clean).isEmpty()) {
            stop("Hold one unenchanted, enchantable item in your main hand.");
            return;
        }
        if (targets.get().isEmpty()) { stop("Choose at least one enchantment first."); return; }
        min = minimum.get();
        all = mode.get() == Match.All;
        var enchantments = registry();
        runTargets = Planner.Targets.forItem(targets.get(), key -> {
            var h = enchantments.get(key).orElse(null);
            return h != null && h.is(EnchantmentTags.IN_ENCHANTING_TABLE)
                && (clean.is(Items.BOOK) || h.value().isPrimaryItem(clean));
        });
        if (runTargets.eligible().isEmpty()) {
            stop("The table cannot give this item any of your selected enchantments.");
            return;
        }
        if (runTargets.requiresMultiple(all)) {
            var allowed = new ArrayList<Holder<Enchantment>>();
            for (var key : runTargets.eligible()) {
                var h = enchantments.getOrThrow(key);
                if (allowed.stream().anyMatch(other -> !Enchantment.areCompatible(other, h))) {
                    stop("These enchantments conflict. Use Any or choose compatible enchantments.");
                    return;
                }
                allowed.add(h);
            }
        }
        if (runTargets.eligible().size() < runTargets.selected().size()) {
            var names = runTargets.eligible().stream()
                .map(key -> enchantments.getOrThrow(key).value().description().getString())
                .sorted().toList();
            info("Looking for %s on %s.", String.join(", ", names), clean.getHoverName().getString());
        }
        go(Step.Table);
    }

    @EventHandler private void tick(TickEvent.Pre event) {
        if (step == null) return;
        if (mc.player == null || mc.level == null || mc.gameMode == null) { walk.release(); disable(); return; }
        if (!mc.player.isAlive() || mc.player.isSpectator()) { disable(); return; }
        if (step == Step.Start && mc.gui.screen() != null) return;
        if (step != Step.Start && ((step != Step.Paused && slot != mc.player.getInventory().getSelectedSlot())
            || !targets.get().equals(runTargets.selected()) || min != minimum.get() || all != (mode.get() == Match.All))) {
            stop("Selection changed. Re-enable to start a new run.");
            return;
        }
        var menu = mc.player.containerMenu;
        if (!menu.getCarried().isEmpty()) { stop("Cursor occupied. Check your inventory."); return; }
        if (owned != null && (menu != owned || !(mc.gui.screen() instanceof AbstractContainerScreen<?> screen)
            || screen.getMenu() != owned || !mc.player.isWithinBlockInteractionRange(station, 0))) {
            stop("Workstation closed or out of reach.");
            return;
        }
        if (wait-- > 0) return;
        if (walk.active() && ++age > 1200) { stop("Walking timed out."); return; }
        if (!walk.active() && step != Step.Paused && ++age > 140) { stop("Timed out waiting for the server. Check your item."); return; }
        if (owned == null && step != Step.OpenTable && step != Step.OpenGrind
            && (mc.gui.screen() != null || menu != mc.player.inventoryMenu)) {
            if (step == Step.Paused) return;
            stop("Another screen opened.");
            return;
        }
        switch (step) {
            case Start -> start();
            case Table -> open(true);
            case Grind -> open(false);
            case OpenTable -> accept(menu, true);
            case OpenGrind -> accept(menu, false);
            case Read -> read((EnchantmentMenu) menu);
            case Result -> result();
            case Output -> output();
            case Paused -> {
                if (!ItemStack.matches(hand(), clean)) stop("Target item changed.");
                else if (xp() >= neededXp && slot == mc.player.getInventory().getSelectedSlot()) { info("XP restored. Resuming."); go(Step.Table); }
            }
        }
    }

    private void open(boolean table) {
        if (!ItemStack.matches(hand(), table ? clean : rolled)) { stop("Target item changed."); return; }
        if (table && xp() < 1) { pause(1); return; }
        if (mc.player.isShiftKeyDown() || mc.player.isUsingItem()) { stop("Release sneak and use first."); return; }
        var block = table ? Blocks.ENCHANTING_TABLE : Blocks.GRINDSTONE;
        String name = table ? "enchanting table" : "grindstone";
        boolean arriving = walk.active();
        if (arriving) {
            if (!autoWalk.get()) { stop("Auto-walk disabled."); return; }
            String error = walk.advance(block);
            if (error != null) { stop(error); return; }
            if (walk.active()) return;
            age = 0;
        }
        var hit = walk.nearby(block);
        if (hit == null) {
            if (arriving || !autoWalk.get()) { stop("Move within reach of the " + name + "."); return; }
            var route = walk.plan(block, searchRange.get());
            if (route == null) { stop("No walkable route to a " + name + " within " + searchRange.get() + " blocks."); return; }
            walk.begin(route);
            return;
        }
        station = hit.getBlockPos().immutable();
        mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, hit);
        go(table ? Step.OpenTable : Step.OpenGrind);
    }

    private void accept(AbstractContainerMenu menu, boolean table) {
        if (menu == mc.player.inventoryMenu) return;
        if (!(table ? menu instanceof EnchantmentMenu : menu instanceof GrindstoneMenu)
            || !(mc.gui.screen() instanceof AbstractContainerScreen<?> screen) || screen.getMenu() != menu
            || !ItemStack.matches(hand(), table ? clean : rolled) || menu.getSlot(0).hasItem()
            || menu.getSlot(1).hasItem() || (!table && menu.getSlot(2).hasItem())) {
            stop("Unexpected workstation contents. Check your inventory.");
            return;
        }
        owned = menu;
        swap(0);
        go(table ? Step.Read : Step.Output);
    }

    // Number-key swaps keep the cursor empty and pin the item to its original hotbar slot.
    private void swap(int index) {
        mc.gameMode.handleContainerInput(owned.containerId, index, slot, ContainerInput.SWAP, mc.player);
    }

    private void read(EnchantmentMenu menu) {
        if (!hand().isEmpty() || !ItemStack.matches(menu.getSlot(0).getItem(), clean)
            || (menu.getSlot(1).hasItem() && !menu.getSlot(1).getItem().is(Items.LAPIS_LAZULI))) {
            stop("Table contents changed."); return;
        }
        var offers = new ArrayList<Planner.Offer>();
        for (int i = 0; i < 3; i++) {
            if (menu.costs[i] <= 0) continue;
            if (menu.enchantClue[i] < 0 || menu.levelClue[i] < 1) return;
            var clue = registry().get(menu.enchantClue[i]).orElse(null);
            if (clue == null) { stop("Unknown enchantment from server."); return; }
            boolean desired = runTargets.eligible().stream().anyMatch(clue::is) && levelOk(clue.value(), menu.levelClue[i]);
            offers.add(new Planner.Offer(i, menu.costs[i], desired, menu.levelClue[i]));
        }
        if (offers.isEmpty()) return;
        String snapshot = offers.toString();
        if (!snapshot.equals(previousOffers)) { previousOffers = snapshot; wait = delay.get(); return; }
        int available = menu.getGoldCount();
        int source = -1;
        for (int i = 2; i < menu.slots.size(); i++) {
            ItemStack stack = menu.getSlot(i).getItem();
            if (stack.is(Items.LAPIS_LAZULI) && (menu.getGoldCount() == 0
                || ItemStack.isSameItemSameComponents(stack, menu.getSlot(1).getItem()))) {
                available += stack.getCount();
                if (source < 0 || stack.getCount() > menu.getSlot(source).getItem().getCount()) source = i;
            }
        }
        boolean free = mc.player.hasInfiniteMaterials();
        var plan = Planner.choose(offers, xp(), free ? 64 : available, misses, limit.get());
        var o = plan.offer();
        switch (plan.action()) {
            case NoOffers -> { return; }
            case Limit -> { returnClean(); stop("Reroll limit reached."); return; }
            case Pause -> { returnClean(); pause(o.required()); return; }
            case Stop -> {
                returnClean();
                stop((o.wanted() ? "Target found. " : "") + "Need level " + o.required()
                    + " and " + o.lapis() + " lapis. Offer left unchanged.");
                return;
            }
            case Buy -> {
                if ((!o.wanted() || runTargets.requiresMultiple(all)) && walk.nearby(Blocks.GRINDSTONE) == null
                    && (!autoWalk.get() || walk.plan(Blocks.GRINDSTONE, searchRange.get()) == null)) {
                    returnClean(); stop("Cannot reach a grindstone. No reroll purchased."); return;
                }
                if (!free && menu.getGoldCount() < o.lapis()) {
                    if (source < 0) { returnClean(); stop("Not enough lapis."); return; }
                    mc.gameMode.handleContainerInput(menu.containerId, source, 0, ContainerInput.QUICK_MOVE, mc.player);
                    wait = delay.get();
                    return;
                }
                buyingTarget = o.wanted();
                mc.gameMode.handleInventoryButtonClick(menu.containerId, o.slot());
                go(Step.Result);
            }
        }
    }

    private void pause(int level) {
        neededXp = level;
        info("Paused for XP. At level %d, select hotbar slot %d to resume.", level, slot + 1);
        go(Step.Paused);
    }

    private void returnClean() {
        swap(0);
        closeOwned();
    }

    private void closeOwned() {
        mc.player.closeContainer();
        owned = null;
    }

    private void result() {
        var stack = owned.getSlot(0).getItem();
        if (stack.isEmpty() || EnchantmentHelper.getEnchantmentsForCrafting(stack).isEmpty()) return;
        if (!hand().isEmpty() || stack.getCount() != 1 || !sameBase(stack)) {
            stop("Unexpected enchanted item. Check your inventory."); return;
        }
        rolled = stack.copy();
        boolean keep = matches(rolled);
        swap(0);
        closeOwned();
        if (!ItemStack.matches(hand(), rolled)) { stop("Could not retrieve the enchanted item."); return; }
        if (keep) {
            info("Kept %s after %d rerolls.", rolled.getHoverName().getString(), misses);
            disable();
        } else if (buyingTarget && !runTargets.requiresMultiple(all)) {
            stop("Server result differed from the offer. Kept the item for inspection.");
        } else {
            misses++;
            go(Step.Grind);
        }
    }

    private boolean sameBase(ItemStack stack) {
        ItemStack base = clean.is(Items.BOOK) ? clean.transmuteCopy(Items.ENCHANTED_BOOK) : clean;
        return ItemStack.matchesIgnoringComponents(base, stack, type ->
            type == DataComponents.ENCHANTMENTS || type == DataComponents.STORED_ENCHANTMENTS);
    }

    private void output() {
        var out = owned.getSlot(2).getItem();
        if (!hand().isEmpty() || !ItemStack.matches(rolled, owned.getSlot(0).getItem())
            || owned.getSlot(1).hasItem() || matches(rolled)) {
            stop("Unexpected grindstone input. Keeping the item."); return;
        }
        if (out.isEmpty()) return;
        if (!ItemStack.matchesIgnoringComponents(clean, out, type -> type == DataComponents.REPAIR_COST)
            || !out.isEnchantable() || !EnchantmentHelper.getEnchantmentsForCrafting(out).isEmpty()) {
            stop("Grindstone would change the item unexpectedly. Keeping the enchantments."); return;
        }
        clean = out.copy();
        swap(2);
        closeOwned();
        if (!ItemStack.matches(hand(), clean)) { stop("Check the grindstone result."); return; }
        go(Step.Table);
    }
}
