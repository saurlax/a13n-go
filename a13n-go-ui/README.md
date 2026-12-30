# Shared Compose controls

Settings, chat, and workspace screens use the internal [components package](src/commonMain/kotlin/com/saurlax/a13ngo/ui/components).
Import the controls from `com.saurlax.a13ngo.ui.components`. Keep state, localized labels, validation, and actions in the screen.

## Choosing a control

| Use | Component |
| --- | --- |
| Primary or secondary action | `A13nButton` with `outlined = true` for secondary actions |
| Inline action or dialog footer | `A13nTextButton` |
| Toolbar or overflow action | `A13nIconButton` with an accessible label |
| Search or inline filtering | `A13nTextField` with a string `hint` |
| Editable form | `A13nTextField` with a persistent `label`, optional `supportingText`, and `isError` |
| Choose one option | `A13nSelect` with display strings and an index callback, or typed items and a name function |
| Boolean preference | `A13nSwitch` |
| Action menu | `A13nDropdownMenu` with `A13nDropdownMenuItem` |
| Sidebar destination | `A13nNavigationItem` |

The typed select uses a dialog on Android and a dropdown on desktop. For a switch with a clickable label, apply `Modifier.switchAction` to the row and pass `onCheckedChange = null` to the switch. This gives the row one action and one keyboard focus target.

## Sizing

[A13nTheme.kt](src/commonMain/kotlin/com/saurlax/a13ngo/ui/components/A13nTheme.kt) defines desktop typography, control sizes, spacing, and shapes. The app supplies colors through `A13nGoTheme`. Android retains Material touch sizing.

| Desktop size | Height | Corner radius | Typical use |
| --- | --- | --- | --- |
| `A13nSize.Small` | 24 dp | 6 dp | Overflow actions |
| `A13nSize.Compact` | 28 dp | 6 dp | Toolbar and text buttons |
| `A13nSize.Default` | 32 dp | 8 dp | Buttons, selectors, and search |

Labeled fields reserve 40 dp for the field body. Multiline content and supporting messages can increase the height. Use layout modifiers for width and placement. Let controls choose their own padding and platform behavior.

## Example

```kotlin
@Composable
internal fun FilterActions(
    query: String, update: (String) -> Unit, hint: String,
    addLabel: String, canAdd: Boolean, add: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(A13nTheme.itemSpacing),
    ) {
        A13nTextField(query, update, Modifier.weight(1f), hint = hint)
        A13nButton(add, enabled = canAdd) { Text(addLabel) }
    }
}
```
