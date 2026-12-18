package ai.antigem.ui.ide

import ai.antigem.data.ide.ProjectSymbols
import ai.antigem.data.ide.SymbolIndex
import android.os.Bundle
import io.github.rosemoe.sora.lang.Language
import io.github.rosemoe.sora.lang.completion.CompletionPublisher
import io.github.rosemoe.sora.lang.completion.SimpleCompletionItem
import io.github.rosemoe.sora.text.CharPosition
import io.github.rosemoe.sora.text.ContentReference

/** Delegate highlighting, pairing and formatting to the tab's normal Sora language. */
internal class SymbolLanguage(original: Language) : Language by original {
    // Sora requests completions on a worker. Publish immutable snapshots and never call Compose from there.
    @Volatile var source: Pair<String, SymbolIndex>? = null

    override fun requireAutoComplete(
        content: ContentReference,
        position: CharPosition,
        publisher: CompletionPublisher,
        extraArguments: Bundle
    ) {
        val (path, index) = source ?: return
        val end = position.column
        if (end < 2) return
        var start = end
        while (start > 0 && end - start < 129) {
            val ch = content.charAt(position.line, start - 1)
            if (!ch.isLetterOrDigit() && ch != '_') break
            start--
        }
        if (end - start !in 2..128) return
        val prefix = buildString {
            for (i in start until end) append(content.charAt(position.line, i))
        }
        for (name in ProjectSymbols.completions(index, path, prefix)) {
            publisher.addItem(SimpleCompletionItem(prefix.length, name))
        }
        publisher.updateList()
    }
}
