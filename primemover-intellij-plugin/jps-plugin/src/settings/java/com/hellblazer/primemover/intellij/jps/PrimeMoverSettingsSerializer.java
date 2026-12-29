/*
 * Copyright (C) 2026 Hal Hildebrand. All rights reserved.
 *
 * This file is part of the Prime Mover IntelliJ Plugin.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 */
package com.hellblazer.primemover.intellij.jps;

import org.jdom.Element;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.jps.model.JpsElementFactory;
import org.jetbrains.jps.model.JpsProject;
import org.jetbrains.jps.model.JpsSimpleElement;
import org.jetbrains.jps.model.ex.JpsElementChildRoleBase;
import org.jetbrains.jps.model.serialization.JpsModelSerializerExtension;
import org.jetbrains.jps.model.serialization.JpsProjectExtensionSerializer;

import java.util.List;

/**
 * Reads the settings that the IDE keeps in .idea/primemover.xml, so that the build process follows them. File,
 * component and option names are those of PrimeMoverSettings in the IDE module.
 * <p>
 * The IDE loads this class too, so it is compiled for the IDE's Java, apart from the other classes here.
 */
public class PrimeMoverSettingsSerializer extends JpsModelSerializerExtension {

    private static final JpsElementChildRoleBase<JpsSimpleElement<Boolean>> ENABLED =
        JpsElementChildRoleBase.create("prime mover enabled");

    /**
     * Whether the transformation is enabled for the project. It is unless the settings say otherwise.
     */
    static boolean isEnabled(JpsProject project) {
        var enabled = project.getContainer().getChild(ENABLED);
        return enabled == null || enabled.getData();
    }

    @Override
    public @NotNull List<? extends JpsProjectExtensionSerializer> getProjectExtensionSerializers() {
        return List.of(new JpsProjectExtensionSerializer("primemover.xml", "PrimeMoverSettings") {
            @Override
            public void loadExtension(@NotNull JpsProject project, @NotNull Element component) {
                // The IDE writes only the options that differ from their defaults
                var enabled = component.getChildren("option").stream()
                                       .filter(option -> "enabled".equals(option.getAttributeValue("name")))
                                       .noneMatch(option -> "false".equals(option.getAttributeValue("value")));
                project.getContainer().setChild(ENABLED, JpsElementFactory.getInstance().createSimpleElement(enabled));
            }
        });
    }
}
