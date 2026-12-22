package io.featurehub.mr.mcp

import io.featurehub.mr.mcp.oauth.McpClientMetadataDocuments
import jakarta.ws.rs.core.HttpHeaders
import jakarta.ws.rs.core.UriInfo
import spock.lang.Specification

class McpDiscoveryResourceSpec extends Specification {
  def "the metadata documents, built from the request's headers, are never kept by a shared cache"() {
    given:
      def headers = Mock(HttpHeaders)
      def uriInfo = Mock(UriInfo)
      uriInfo.baseUri >> new URI('http://localhost:8085/')
      def resource = new McpDiscoveryResource(new McpClientMetadataDocuments())
    expect:
      [resource.protectedResource(headers, uriInfo), resource.authorizationServer(headers, uriInfo)].every {
        it.getHeaderString('Cache-Control').split(',')*.trim().contains('private')
      }
  }
}
