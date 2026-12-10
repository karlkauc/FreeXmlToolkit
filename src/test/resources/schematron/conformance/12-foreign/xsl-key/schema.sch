<?xml version="1.0" encoding="UTF-8"?>
<schema xmlns="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt2" xmlns:xsl="http://www.w3.org/1999/XSL/Transform" xmlns:xs="http://www.w3.org/2001/XMLSchema" xmlns:f="urn:f">
  <xsl:key name="order-by-id" match="order" use="@id"/>
  <pattern>
    <rule context="ref"><assert test="key('order-by-id', @to)">Unknown order <value-of select="@to"/></assert></rule>
  </pattern>
</schema>
