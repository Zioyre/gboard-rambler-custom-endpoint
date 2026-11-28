package dev.zioyre.ramblercustomendpoint.patches

/** Smali model of the Gboard 18.5.4 classes our resolver anchors on (shapes taken from the real APK). */
internal object SyntheticGboard {
    val AGENTIC = """
        .class public Lfhv;
        .super Lohq;
        .field public static final a:Ljava/lang/Object;
        .field public final b:Landroid/content/Context;
        .field public c:Lfkj;
        .field public h:Landroid/view/inputmethod/EditorInfo;

        .method public constructor <init>(Landroid/content/Context;Ljava/lang/Object;)V
            .registers 4
            invoke-direct {p0}, Lohq;-><init>()V
            iput-object p1, p0, Lfhv;->b:Landroid/content/Context;
            const-string v0, "com/google/android/apps/inputmethod/libs/agenticdictation/extension/AgenticDictationExtension"
            return-void
        .end method

        .method public C()Z
            .registers 10
            iget-object v0, p0, Lfhv;->c:Lfkj;
            const/4 v1, 0x0
            if-eqz v0, :idle_fail
            invoke-virtual {v0}, Lfkj;->h()Lfkw;
            move-result-object v2
            sget-object v4, Lfkw;->a:Lfkw;
            if-ne v2, v4, :busy
            const-string v7, "maybeShowOnboardingOrEduAndProceed"
            sget-object v9, Lfhv;->a:Ljava/lang/Object;
            const/4 v3, 0x1
            return v3
            :busy
            const/4 v3, 0x1
            return v3
            :idle_fail
            return v1
        .end method

        .method final I(Landroid/view/inputmethod/EditorInfo;)V
            .registers 26
            move-object/from16 v4, v24
            move-object/from16 v6, v25
            const-string v0, "onActivateInternal"
            iput-object v6, v4, Lfhv;->h:Landroid/view/inputmethod/EditorInfo;
            return-void
        .end method

        .method public final hj()V
            .registers 6
            const-string v0, "onDeactivate"
            return-void
        .end method

        .method public final hU()V
            .registers 7
            const-string v0, "rambler selector default (GboardWu wraps this)"
            return-void
        .end method

        .method public final h(Landroid/view/inputmethod/EditorInfo;Lpcn;)V
            .registers 9
            const/4 v0, 0x0
            invoke-interface {p2, v0, v0, p1}, Lpcn;->h(IILjava/lang/CharSequence;)Z
            return-void
        .end method

        .method public final u()Lpcn;
            .registers 5
            const/4 v0, 0x0
            return-object v0
        .end method

        .method public final v()Lpdx;
            .registers 2
            const/4 v0, 0x0
            return-object v0
        .end method
    """

    val UI_MANAGER = """
        .class public Lfkj;
        .super Ljava/lang/Object;
        .method public final h()Lfkw;
            .registers 2
            sget-object v0, Lfkw;->a:Lfkw;
            return-object v0
        .end method
    """

    val UI_STATE = """
        .class public final enum Lfkw;
        .super Ljava/lang/Enum;
        .field public static final enum a:Lfkw;
    """

    val PCN = """
        .class public interface abstract Lpcn;
        .super Ljava/lang/Object;
        .method public abstract E(Ljava/lang/CharSequence;ILjava/lang/Object;)V
        .end method
        .method public abstract J()Ljava/lang/CharSequence;
        .end method
        .method public abstract K(I)Ljava/lang/CharSequence;
        .end method
        .method public abstract L(I)Ljava/lang/CharSequence;
        .end method
        .method public abstract h(IILjava/lang/CharSequence;)Z
        .end method
        .method public abstract k()Landroid/view/inputmethod/EditorInfo;
        .end method
        .method public abstract q(Ljava/lang/CharSequence;I)V
        .end method
        .method public abstract u()V
        .end method
        .method public abstract y(I)V
        .end method
    """

    private fun traced(name: String, sig: String, trace: String, regs: Int, ret: String) = """
        .method public final $name$sig
            .registers $regs
            const-string v0, "$trace"
            invoke-static {v0}, Landroid/os/Trace;->beginSection(Ljava/lang/String;)V
            $ret
        .end method
    """

    val PCG = """
        .class public final Lpcg;
        .super Ljava/lang/Object;
        .implements Lpcn;
    """ + traced("E", "(Ljava/lang/CharSequence;ILjava/lang/Object;)V", "InputConnectionWrapper.setComposingText", 5, "return-void") +
        traced("J", "()Ljava/lang/CharSequence;", "InputConnectionWrapper.getSelectedText", 2, "const/4 v0, 0x0\nreturn-object v0") +
        traced("K", "(I)Ljava/lang/CharSequence;", "InputConnectionWrapper.getTextAfterCursor", 3, "const/4 v0, 0x0\nreturn-object v0") +
        traced("L", "(I)Ljava/lang/CharSequence;", "InputConnectionWrapper.getTextBeforeCursor", 3, "const/4 v0, 0x0\nreturn-object v0") +
        traced("h", "(IILjava/lang/CharSequence;)Z", "InputConnectionWrapper.replaceText", 5, "const/4 v0, 0x0\nreturn v0") +
        """
        .method public final k()Landroid/view/inputmethod/EditorInfo;
            .registers 2
            const/4 v0, 0x0
            return-object v0
        .end method
        """ +
        traced("q", "(Ljava/lang/CharSequence;I)V", "InputConnectionWrapper.commitText", 4, "return-void") +
        traced("u", "()V", "InputConnectionWrapper.finishComposingText", 2, "return-void") +
        traced("y", "(I)V", "InputConnectionWrapper.performEditorAction", 3, "return-void")

    val PREFERENCE = """
        .class public Landroidx/preference/Preference;
        .super Ljava/lang/Object;
        .field public final j:Landroid/content/Context;
        .field public s:Landroid/content/Intent;
        .field public v:Z

        .method public final I()V
            .registers 2
            iget-boolean v0, v1, Landroidx/preference/Preference;->v:Z
            if-eqz v0, :done
            iget-object v0, v1, Landroidx/preference/Preference;->s:Landroid/content/Intent;
            if-eqz v0, :done
            iget-object v1, v1, Landroidx/preference/Preference;->j:Landroid/content/Context;
            invoke-virtual {v1, v0}, Landroid/content/Context;->startActivity(Landroid/content/Intent;)V
            :done
            return-void
        .end method
    """

    val CONFIG = """
        .class public final Ldev/zioyre/ramblercustomendpoint/CustomEndpointConfig;
        .super Ljava/lang/Object;
        .field public static PATCHED:Z
    """ + Hooks.configValues(SyntheticTargetsHolder.placeholder).keys.joinToString("\n") { key ->
        ".field public static $key:Ljava/lang/String;"
    }

    fun all(): List<String> = listOf(AGENTIC, UI_MANAGER, UI_STATE, PCN, PCG, PREFERENCE)
}

/** Field names only; values unused (lets the synthetic config mirror the real ABI). */
internal object SyntheticTargetsHolder {
    val placeholder: ResolvedTargets by lazy {
        val classes = DexTestSupport.assemble(*SyntheticGboard.all().toTypedArray())
        DynamicResolver.resolveAll(ListClassIndex(classes))
    }
}
