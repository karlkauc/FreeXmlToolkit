<?xml version="1.0" encoding="UTF-8"?>
<schema xmlns="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt3" xmlns:xsl="http://www.w3.org/1999/XSL/Transform" xmlns:xs="http://www.w3.org/2001/XMLSchema" xmlns:f="urn:f">
  <ns prefix="f" uri="urn:f"/>
  <xsl:function name="f:value" as="xs:decimal">
    <xsl:param name="item" as="element()"/>
    <xsl:sequence select="xs:decimal($item/@qty) * xs:decimal($item/@price)"/>
  </xsl:function>
  <pattern>
    <rule context="item"><assert test="f:value(.) gt 0">Item value <value-of select="f:value(.)"/></assert></rule>
  </pattern>
</schema>
