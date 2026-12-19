package pl.gandus.snnc.creative;

import java.util.Set;

/** Only the listed builder commands are granted. No wildcard or admin permissions. */
final class WorldEditAccess {
    static final Set<String> NODES=Set.of(
        "worldedit.wand","worldedit.selection.pos","worldedit.selection.hpos",
        "worldedit.selection.size","worldedit.selection.expand","worldedit.selection.contract",
        "worldedit.selection.shift","worldedit.selection.sel",
        "worldedit.region.set","worldedit.region.replace","worldedit.region.walls","worldedit.region.faces",
        "worldedit.region.stack","worldedit.region.move","worldedit.region.line",
        "worldedit.clipboard.copy","worldedit.clipboard.paste","worldedit.clipboard.rotate","worldedit.clipboard.flip",
        "worldedit.history.undo.self","worldedit.history.redo.self","worldedit.help"
    );
    private WorldEditAccess(){}
}
