---
type: feature
---
Features page: a feature's value is now edited on a page of its own instead of a side panel, with an address you can copy and send to someone (**Copy link**). The page has a button for each environment to move between them, and asks before you leave it with unsaved changes. The search and filters of the features table are kept in its address too, so they are still there when you come back from a value.

The features table has been redesigned:

* production environments are marked, and the features and the environments' names stay in view however far you scroll
* a value's strategies are counted, with a letter for each kind, and listed when you click the count; **Comfortable** rows always list them, and say when each value was changed and by whom
* what the table is narrowed to is shown above it, each filter with its own button to remove it, and **Clear all**
* it says which features are showing, and can be sorted either way
* HTTP headers of webhooks and of external Slack delivery are typed straight into their table, with the buttons for each one beside it

Also fixed: searching, filtering and changing the rows per page start again at the first page, moving between pages keeps the feature filter, the page last looked at is the one opened again, and switching application shows the right page number. A search or page that fails to load now says so, and a value that fails to save stays on the page to try again. The edit button of a portfolio strategy, on a feature's value, opens that strategy.

Renaming a webhook's HTTP header removes the one of the old name, and one deleted and then added again is kept. Clearing or decrypting a Slack delivery header saves the value shown, rather than leaving its placeholder. An application of another portfolio is no longer selected when you switch portfolio while the last one is still loading.

The Admin UI no longer uses the Syncfusion table library.
