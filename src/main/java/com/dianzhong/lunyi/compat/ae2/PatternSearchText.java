package com.dianzhong.lunyi.compat.ae2;

import appeng.api.crafting.IPatternDetails;
import java.util.Locale;

public final class PatternSearchText {
    private PatternSearchText() {}

    public static String withMaterials(String outputNames, IPatternDetails pattern) {
        var text = new StringBuilder(outputNames);
        for (var output : pattern.getOutputs()) {
            text.append('\n').append(output.what().getId());
        }
        for (var input : pattern.getInputs()) {
            for (var option : input.getPossibleInputs()) {
                text.append('\n').append(option.what().getDisplayName().getString());
                text.append('\n').append(option.what().getId());
            }
        }
        return text.toString().toLowerCase(Locale.ROOT);
    }
}
