package io.featurehub.edge.bucket;

import io.featurehub.edge.client.ClientConnection;

public interface TimedBucketSlot {
  /**
   * @return false if this slot has already been expired and will never expire the connection: put it in another one
   */
  boolean addConnection(ClientConnection conn);

  void swapConnection(ClientConnection conn, TimedBucket newBucket);

  Object numConnections();
}
