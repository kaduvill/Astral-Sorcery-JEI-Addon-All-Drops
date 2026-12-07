package com.kaduvill.asjeialldrops.ore;

import hellfirepvp.astralsorcery.common.base.OreTypes;
import hellfirepvp.astralsorcery.common.base.sets.OreEntry;
import hellfirepvp.astralsorcery.common.data.config.Config;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.oredict.OreDictionary;

/** Read-only adapter for AS 1.10.27's OreTypes. Never invokes its random/mutating selector. */
public final class AstralOreTableReader {
    private final Field entries = field(OreTypes.class, "oreDictWeights");
    private final Field total = field(OreTypes.class, "totalWeight");
    private final Method blockState = Class.forName("hellfirepvp.astralsorcery.common.util.ItemUtils")
            .getMethod("createBlockState", ItemStack.class);

    public AstralOreTableReader() throws ReflectiveOperationException {}

    public OreTable read(OreTypes registry, boolean placedBlocks) throws ReflectiveOperationException {
        return read(registry, placedBlocks, false);
    }

    /** Evorsio chooses configured rows uniformly, including rows whose weight is zero. */
    public OreTable readUniform(OreTypes registry, boolean placedBlocks) throws ReflectiveOperationException {
        return read(registry, placedBlocks, true);
    }

    /** An empty table throws in AS's uniform selector; an all-invalid table merely exhausts its retries. */
    public boolean isEmpty(OreTypes registry) throws ReflectiveOperationException {
        return ((List<?>) entries.get(registry)).isEmpty();
    }

    private OreTable read(OreTypes registry, boolean placedBlocks, boolean uniform) throws ReflectiveOperationException {
        List<?> loaded = new ArrayList<>((List<?>) entries.get(registry));
        Set<String> excluded = new HashSet<>();
        for (String modId : Config.modidOreGenBlacklist) excluded.add(modId);
        int[] weights = new int[loaded.size()];
        boolean[] valid = new boolean[loaded.size()];
        List<ItemStack> stacks = new ArrayList<>(loaded.size());
        for (int i = 0; i < loaded.size(); i++) {
            OreEntry entry = (OreEntry) loaded.get(i);
            weights[i] = entry.weight;
            ItemStack selected = resolve(entry.oreName, excluded);
            // A nonempty selected stack ends AS's retries, even if block placement then fails.
            valid[i] = !selected.isEmpty();
            stacks.add(placedBlocks && valid[i] ? placedOutput(selected) : selected);
        }
        OreProbabilities.Result chances = uniform ? OreProbabilities.calculateUniform(valid, 150)
                : OreProbabilities.calculate(
                        OreProbabilities.selectionProbabilities(weights, total.getDouble(registry)), valid, 0, 150);
        double[] probabilities = chances.getProbabilities();
        double failed = chances.getNoResultProbability();
        OreTable.Builder outputs = new OreTable.Builder();
        for (int i = 0; i < stacks.size(); i++) {
            if (stacks.get(i).isEmpty()) failed += probabilities[i];
            else outputs.add(stacks.get(i), probabilities[i]);
        }
        return outputs.build(Math.min(1, failed));
    }

    private static ItemStack resolve(String oreName, Set<String> excluded) {
        List<ItemStack> candidates = OreDictionary.getOres(oreName, false);
        // AS walks forward and keeps the last eligible stack. Work on a copy of that stack.
        for (int i = candidates.size() - 1; i >= 0; i--) {
            ItemStack candidate = candidates.get(i);
            if (candidate == null || candidate.isEmpty()) continue;
            ResourceLocation id = candidate.getItem().getRegistryName();
            if (id == null || excluded.contains(id.getNamespace())
                    || Block.getBlockFromItem(candidate.getItem()) == Blocks.AIR
                    || candidate.getItem().getClass().getName().toLowerCase(Locale.ROOT).contains("greg")) continue;
            ItemStack copy = candidate.copy();
            if (copy.getItemDamage() == OreDictionary.WILDCARD_VALUE) copy.setItemDamage(0);
            copy.setCount(1);
            return copy;
        }
        return ItemStack.EMPTY;
    }

    private ItemStack placedOutput(ItemStack selected) throws ReflectiveOperationException {
        IBlockState state = (IBlockState) blockState.invoke(null, selected);
        if (state == null) return ItemStack.EMPTY;
        ItemStack display = new ItemStack(state.getBlock(), 1, state.getBlock().getMetaFromState(state));
        if (display.isEmpty()) display = selected.copy();
        display.setTagCompound(null);
        return display;
    }

    static Field field(Class<?> owner, String name) throws NoSuchFieldException {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }
}
