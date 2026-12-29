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

  def "served under a path, the issuer's metadata is found where RFC 8414 puts it: the issuer's path after the well-known part"() {
    given: "FeatureHub at http://localhost:8085/ling/, asked at the root"
      def headers = Mock(HttpHeaders)
      def uriInfo = Mock(UriInfo)
      uriInfo.baseUri >> new URI('http://localhost:8085/')
      def resource = new McpDiscoveryResource(new McpClientMetadataDocuments())
      resource.urlPath = '/ling/'
    when:
      def server = resource.prefixedAuthorizationServer('ling', headers, uriInfo)
      def protectedResource = resource.prefixedProtectedResource('ling', headers, uriInfo)
    then: "the issuer and its endpoints stay under /ling"
      server.status == 200
      server.entity['issuer'] == 'http://localhost:8085/ling/mcp/oauth'
      server.entity['authorization_endpoint'] == 'http://localhost:8085/ling/mcp/oauth/authorize'
      server.entity['token_endpoint'] == 'http://localhost:8085/ling/mcp/oauth/token'
      server.getHeaderString('Cache-Control').contains('private')
      protectedResource.status == 200
      protectedResource.entity['resource'] == 'http://localhost:8085/ling/mcp'
      protectedResource.entity['authorization_servers'] == ['http://localhost:8085/ling/mcp/oauth']
  }

  def "a path FeatureHub isn't served under, or one asked for under that path again, has no metadata"() {
    given:
      def headers = Mock(HttpHeaders)
      def uriInfo = Mock(UriInfo)
      uriInfo.baseUri >> new URI(base)
      def resource = new McpDiscoveryResource(new McpClientMetadataDocuments())
      resource.urlPath = urlPath
    expect:
      resource.prefixedAuthorizationServer(prefix, headers, uriInfo).status == 404
      resource.prefixedProtectedResource(prefix, headers, uriInfo).status == 404
    where:
      base                            | urlPath  | prefix
      'http://localhost:8085/'        | '/ling/' | 'orm'
      'http://localhost:8085/'        | '/'      | 'ling'
      'http://localhost:8085/ling/'   | '/ling/' | 'ling'
  }
}
