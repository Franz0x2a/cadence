package com.cadence.api.common;

import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;

public final class IdGenerator {

    private final Supplier<UUID> uuidSupplier;

    public IdGenerator() {
        this(UUID::randomUUID);
    }

    public IdGenerator(Supplier<UUID> uuidSupplier) {
        this.uuidSupplier = Objects.requireNonNull(uuidSupplier, "uuidSupplier");
    }

    public String create(String prefix) {
        return prefix + "_" + uuidSupplier.get().toString().replace("-", "");
    }
}
