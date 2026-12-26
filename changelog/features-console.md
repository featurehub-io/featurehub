---
type: feature
---
Features page: a feature's value is now edited on a page of its own instead of a side panel, with an address you can copy and send to someone (**Copy link**). The page has a button for each environment to move between them, and asks before you go to another page of the console with unsaved changes (not when you close or reload the browser tab). The search and filters of the features table are kept in its address too, and remembered for each application until you reload or sign out, so they are still there when you come back from a value or any other page. An address with a search or filters says which application they are for, and doesn't narrow another application's features.

The features table has been redesigned:

* production environments are marked, and the features and the environments' names stay in view however far you scroll
* a value's strategies are counted, and listed when you click the count, each with an edge in the colour of its kind; **Comfortable** rows always list them, and pointing at one shows its kind and the value it serves, up to 15 lines of it
* the default value is marked with the word "default", there and on the page of a value
* feature types, feature filters and **Show archived** are together in one **Filters** menu, which says how many are on. A long list of feature filters can be searched, there is a link to manage them, and the menu says so when there are none yet
* a separate **Environments** menu chooses which environments are shown, says how many are, and can show them all again
* what the table is narrowed to is shown above it, each filter with its own button to remove it, and **Clear all** (archived features are included in both)
* it says which features are showing, and can be sorted by key, either way
* HTTP headers of webhooks and of external Slack delivery are typed straight into their table, with the buttons for each one beside it

Also fixed: searching, filtering and changing the rows per page start again at the first page, moving between pages keeps the feature filter, the page last looked at is the one opened again, and switching application shows the right page number. Leaving the page while its feature filters are still loading no longer shows an error. A search or page that fails to load now says so, and a value that fails to save stays on the page to try again. The edit button of a portfolio strategy, on a feature's value, opens that strategy.

Renaming a webhook's HTTP header removes the one of the old name, and one deleted and then added again is kept. Clearing a Slack delivery header saves it as cleared, rather than leaving its placeholder, and one that is decrypted to look at it is still saved encrypted. A header's name can't be empty or the same as another's, and spaces around it are dropped: a webhook header marked to be encrypted was saved as plain text if its name ended with a space, and a Slack one if it started or ended with one. To encrypt a header like that you already have, mark it to be encrypted again, save, and consider changing the secret. Deleting a webhook header whose name contains `.deleted` no longer deletes another header instead. A number that isn't valid yet can't be saved as a feature's value. A value's strategies are listed in the order they are checked. An application of another portfolio is no longer selected when you switch portfolio while the last one is still loading.

The Admin UI no longer uses the Syncfusion table library.
