package fr.pandoramc.content;

import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.jetbrains.annotations.Nullable;

import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponentType;

/**
 * Composants par défaut d'un item de la plateforme, modifiables pendant la partie.
 * Chaque ItemStack lit les composants par défaut de son item à chaque fois : changer
 * {@link #overrides} change donc tout de suite tous les items, même ceux déjà dans les inventaires.
 * Optional.empty() = composant retiré.
 */
final class LiveComponents implements DataComponentMap {
    final DataComponentMap base;
    volatile Map<DataComponentType<?>, Optional<?>> overrides = Map.of();

    LiveComponents(DataComponentMap base) {
        this.base = base;
    }

    @Override
    @Nullable
    @SuppressWarnings("unchecked")
    public <T> T get(DataComponentType<? extends T> type) {
        Optional<?> value = overrides.get(type);
        if (value != null) return (T) value.orElse(null);
        return base.get(type);
    }

    @Override
    public Set<DataComponentType<?>> keySet() {
        Map<DataComponentType<?>, Optional<?>> current = overrides;
        if (current.isEmpty()) return base.keySet();
        Set<DataComponentType<?>> keys = new HashSet<>(base.keySet());
        current.forEach((type, value) -> {
            if (value.isPresent()) keys.add(type);
            else keys.remove(type);
        });
        return keys;
    }
}
