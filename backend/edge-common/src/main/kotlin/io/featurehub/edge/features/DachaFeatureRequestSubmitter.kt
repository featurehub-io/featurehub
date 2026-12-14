package io.featurehub.edge.features

import io.featurehub.edge.KeyParts
import io.featurehub.edge.strategies.ClientContext

/**
 * This knows how to request for a bunch of keys from Dacha and returns a list of environments. If
 * there is no access or no data for an environment the features are empty.
 */
interface DachaFeatureRequestSubmitter {
  /*
   * this requester has a result (or has been given up on), don't use it again. It is a callback used by the actual
   * process for requesting. Only this requester is forgotten: a newer one for the same key is left alone.
   */
  fun requestForKeyComplete(requester: FeatureRequester)

  /*
   * Requests a bunch of environment details from Dacha in the most efficient way possible
   */
  fun request(keys: List<KeyParts>, context: ClientContext, etags: EtagStructureHolder): List<FeatureRequestResponse>
}
