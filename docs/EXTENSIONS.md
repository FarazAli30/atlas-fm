# Extension SDK
Kotlin: implement `Ext` (`app/.../Ext.kt`) and add it to `Exts.first`.
```kotlin
object MyExt : Ext {
  override val id = "my"; override val name = "My ext"; override val desc = "…"
  override fun targets(i: Item) = if (i.ext == "foo") listOf("bar") else emptyList()   // converter wheel
  override suspend fun convert(c: Context, i: Item, f: File, to: String, out: File): Boolean { …; return true }
  override fun claims(i: Item) = i.ext == "foo"                                       // Quick Look
  @Composable override fun Preview(i: Item, f: File) { Text("…") }
  override fun itemActs(vm: VM, l: List<Item>) = listOf("Do thing" to { … })          // context menu
}
```
Declarative: a `.zip` with `extension.json` at its root; open it in the file manager → Install as extension.
```json
{"name":"Edit in Foo","version":"1","commands":[{"id":"edit","title":"Edit in Foo","accepts":["txt","md"],
 "intent":{"action":"android.intent.action.EDIT","package":"com.foo.app","mime":"text/plain"}}]}
```
Icon packs: open a VS Code `.vsix` icon theme → Install as icon pack.
