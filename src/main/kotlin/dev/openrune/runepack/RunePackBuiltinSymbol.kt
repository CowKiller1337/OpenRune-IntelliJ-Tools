package dev.openrune.runepack

import com.intellij.navigation.ItemPresentation
import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project
import com.intellij.openapi.project.guessProjectDir
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiManager
import com.intellij.psi.PsiNamedElement
import com.intellij.psi.impl.FakePsiElement
import javax.swing.Icon

/**
 * Built-in RunePack API + phase symbols for Ctrl+Click, Find Usages, and hover docs.
 */
@Service(Service.Level.PROJECT)
class RunePackBuiltinService(private val project: Project) {
    private val symbols = LinkedHashMap<String, RunePackBuiltinSymbol>()
    private val phases = LinkedHashMap<String, RunePackPhaseSymbol>()

    fun get(qualifiedName: String): RunePackBuiltinSymbol =
        symbols.getOrPut(qualifiedName) {
            val meta = BUILTINS[qualifiedName]
            RunePackBuiltinSymbol(
                project,
                qualifiedName,
                meta?.signature ?: qualifiedName,
                meta?.description ?: "RunePack API",
            )
        }

    fun getPhase(name: String): RunePackPhaseSymbol =
        phases.getOrPut(name) {
            val meta = PHASES[name] ?: Meta(name, "RunePack pack phase.")
            RunePackPhaseSymbol(project, name, meta.signature, meta.description)
        }

    companion object {
        data class Meta(val signature: String, val description: String)

        val BUILTINS =
            mapOf(
                "oc.addiop" to
                    Meta(
                        "oc.addiop(obj, option[, index])",
                        "Adds an inventory interface option during cache pack. " +
                            "Pass <code>index</code> to choose the slot from script logic.",
                    ),
                "oc.equipable" to
                    Meta(
                        "oc.equipable(obj): Boolean",
                        "True when the item has an equip slot and option 2 is Wield/Wear (ignore case).",
                    ),
                "oc.equipslot" to
                    Meta(
                        "oc.equipslot(obj): Int",
                        "Returns the item's equip slot (-1 if none).",
                    ),
                "oc.iop" to
                    Meta(
                        "oc.iop(obj, index): String?",
                        "Returns interface option text at index, or null.",
                    ),
                "oc.iops" to
                    Meta(
                        "oc.iops(obj): List",
                        "Returns the item's interface options as a list (indices 0..4).",
                    ),
                "indexOfFirst" to
                    Meta(
                        "list.indexOfFirst([from]) { … }",
                        "First index (from optional start) where the predicate is true, or -1.",
                    ),
                "indexOfFirstBlank" to
                    Meta(
                        "list.indexOfFirstBlank([from])",
                        "First index of a null/blank entry, optionally starting at <code>from</code>.",
                    ),
                "indexOfFirstNull" to
                    Meta(
                        "list.indexOfFirstNull([from])",
                        "First index of a null entry, optionally starting at <code>from</code>.",
                    ),
                "first" to
                    Meta(
                        "first(list) / first(list) { … }",
                        "First element, or first matching the predicate (null if none).",
                    ),
                "filter" to
                    Meta(
                        "filter(list) { … }",
                        "Elements matching the predicate.",
                    ),
                "any" to Meta("any(list) { … }", "True if any element matches."),
                "all" to Meta("all(list) { … }", "True if every element matches."),
                "map" to Meta("map(list) { … }", "Transform each element."),
                "size" to Meta("size(list) / list.size()", "List length."),
                "get" to Meta("get(list, i) / list.get(i)", "Element at index, or null."),
                "range" to
                    Meta(
                        "range(n) / range(start, end)",
                        "Returns ints <code>0 until n</code> or <code>start until end</code> for for-loops.",
                    ),
                "blank" to
                    Meta(
                        "blank(value): Boolean",
                        "True when value is null or a blank string.",
                    ),
                "print" to
                    Meta(
                        "print(message)",
                        "Logs a message while packing (no trailing newline).",
                    ),
                "println" to
                    Meta(
                        "println(message)",
                        "Logs a message while packing.",
                    ),
            )

        val PHASES =
            mapOf(
                "after_db" to
                    Meta(
                        "[after_db.name]",
                        "Runs after <b>PackDBTables</b>. Use this phase to stamp item options from DB data, e.g. " +
                            "<code>for obj in db.toolbelt_slots.allowed_items { … }</code>.",
                    ),
                "after_config" to
                    Meta(
                        "[after_config.name]",
                        "Runs after <b>PackConfig</b>. Use when you need configs packed first " +
                            "(not yet wired in CacheTools unless you add it).",
                    ),
            )

        fun getInstance(project: Project): RunePackBuiltinService =
            project.getService(RunePackBuiltinService::class.java)
    }
}

class RunePackBuiltinSymbol(
    private val project: Project,
    private val qualifiedName: String,
    private val signature: String,
    private val description: String,
) : FakePsiElement(),
    PsiNamedElement {
    override fun getProject(): Project = project

    override fun getParent(): PsiElement {
        val dir = project.guessProjectDir()?.let { PsiManager.getInstance(project).findDirectory(it) }
        return dir ?: this
    }

    override fun getName(): String = qualifiedName

    override fun setName(name: String): PsiElement = this

    override fun getText(): String = signature

    override fun getPresentation(): ItemPresentation =
        object : ItemPresentation {
            override fun getPresentableText(): String = signature

            override fun getLocationString(): String = "RunePack API"

            override fun getIcon(unused: Boolean): Icon = RunePackIcons.FILE
        }

    override fun canNavigate(): Boolean = true

    override fun canNavigateToSource(): Boolean = true

    override fun navigate(requestFocus: Boolean) {
        com.intellij.find.FindManager.getInstance(project).findUsages(this)
    }

    fun documentation(): String =
        """
        <div class="definition"><pre>$signature</pre></div>
        <div class="content">
          <p>$description</p>
          <p><b>RunePack</b> built-in — Ctrl+Click / Alt+F7 lists call sites in <code>.rp</code> scripts.</p>
        </div>
        """.trimIndent()

    override fun equals(other: Any?): Boolean =
        other is RunePackBuiltinSymbol && other.qualifiedName == qualifiedName && other.project == project

    override fun hashCode(): Int = qualifiedName.hashCode()
}

class RunePackPhaseSymbol(
    private val project: Project,
    private val phaseName: String,
    private val signature: String,
    private val description: String,
) : FakePsiElement(),
    PsiNamedElement {
    override fun getProject(): Project = project

    override fun getParent(): PsiElement {
        val dir = project.guessProjectDir()?.let { PsiManager.getInstance(project).findDirectory(it) }
        return dir ?: this
    }

    override fun getName(): String = phaseName

    override fun setName(name: String): PsiElement = this

    override fun getText(): String = signature

    override fun getPresentation(): ItemPresentation =
        object : ItemPresentation {
            override fun getPresentableText(): String = signature

            override fun getLocationString(): String = "RunePack phase"

            override fun getIcon(unused: Boolean): Icon = RunePackIcons.FILE
        }

    override fun canNavigate(): Boolean = true

    override fun canNavigateToSource(): Boolean = true

    override fun navigate(requestFocus: Boolean) {
        com.intellij.find.FindManager.getInstance(project).findUsages(this)
    }

    fun documentation(): String =
        """
        <div class="definition"><pre>$signature</pre></div>
        <div class="content">
          <p>$description</p>
          <p>Iterate packed DB rows with <code>db.&lt;table&gt;.&lt;column&gt;</code> (gamevals: <code>dbtable</code> / <code>dbcol</code>).</p>
        </div>
        """.trimIndent()

    override fun equals(other: Any?): Boolean =
        other is RunePackPhaseSymbol && other.phaseName == phaseName && other.project == project

    override fun hashCode(): Int = phaseName.hashCode()
}
