import java.lang.classfile.*;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.constant.ClassDesc;
import java.nio.file.*;

class PatchIceTarget {
    public static void main(String[] args) throws Exception {
        var cf = ClassFile.of();
        var model = cf.parse(Path.of(args[0]));
        String root = "me.aleksilassila.litematica.printer.";
        var utils = ClassDesc.of(root + "utils.BlockStateUtils");
        var guide = ClassDesc.of(root + "guide.guides.WaterGuide");
        int[] hits = {0};
        // Preserve the original NOT_MINE exit and leave advanceScan unchanged.
        var result = cf.transformClass(model, ClassTransform.transformingMethodBodies(
            m -> m.methodName().equalsString("handle"), (b, e) -> {
                if (e instanceof InvokeInstruction i && i.opcode() == Opcode.INVOKESTATIC
                        && i.owner().asSymbol().equals(utils) && i.name().equalsString("isWaterBlock")
                        && i.type().equalsString("(Lnet/minecraft/world/level/block/state/BlockState;)Z")) {
                    hits[0]++;
                    b.invokestatic(guide, "isIceTarget", i.typeSymbol());
                } else b.with(e);
            }));
        if (hits[0] != 1) throw new IllegalStateException("Unexpected ice guards: " + hits[0]);
        Files.write(Path.of(args[1]), result);
    }
}
