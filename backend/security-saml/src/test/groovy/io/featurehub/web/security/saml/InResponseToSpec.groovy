package io.featurehub.web.security.saml

import spock.lang.Specification

class InResponseToSpec extends Specification {
  static String encode(String xml) {
    return Base64.encoder.encodeToString(xml.getBytes('UTF-8'))
  }

  def "the request a response answers is read from the response element"() {
    expect:
      FeatureHubSamlResponseImpl.inResponseToOf(encode(xml)) == expected
    where:
      xml                                                                                                                                || expected
      '<samlp:Response xmlns:samlp="urn:oasis:names:tc:SAML:2.0:protocol" ID="r1" InResponseTo="FEATUREHUBling" Version="2.0"/>'        || 'FEATUREHUBling'
      '<samlp:Response xmlns:samlp="urn:oasis:names:tc:SAML:2.0:protocol" ID="r2" Version="2.0"/>'                                       || null
      '<samlp:Response xmlns:samlp="urn:oasis:names:tc:SAML:2.0:protocol" ID="r3" InResponseTo="" Version="2.0"/>'                      || null
  }

  def "an InResponseTo deeper in the response (in the assertion's subject) doesn't count as the response's"() {
    given:
      def xml = '''<samlp:Response xmlns:samlp="urn:oasis:names:tc:SAML:2.0:protocol" ID="r4" Version="2.0">
        <saml:Assertion xmlns:saml="urn:oasis:names:tc:SAML:2.0:assertion"><saml:Subject><saml:SubjectConfirmation>
        <saml:SubjectConfirmationData InResponseTo="FEATUREHUBorm"/></saml:SubjectConfirmation></saml:Subject></saml:Assertion>
      </samlp:Response>'''
    expect: "the library's isValid(requestId) checks that one"
      FeatureHubSamlResponseImpl.inResponseToOf(encode(xml)) == null
  }

  def "a response with an external entity isn't read"() {
    given:
      def xml = '''<?xml version="1.0"?><!DOCTYPE r [<!ENTITY x SYSTEM "file:///etc/passwd">]>
        <samlp:Response xmlns:samlp="urn:oasis:names:tc:SAML:2.0:protocol" ID="r5" InResponseTo="&x;"/>'''
    expect:
      FeatureHubSamlResponseImpl.inResponseToOf(encode(xml)) == null
  }
}
