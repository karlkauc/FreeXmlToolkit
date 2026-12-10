<?xml version="1.0" encoding="UTF-8"?>
<schema xmlns="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt3" schematronEdition="2025">
  <param name="limit" value="100" as="xs:integer"/>
  <param name="label" value="'orders'"/>
  <pattern>
    <rule context="order">
      <assert test="number(@total) le $limit">Total of <value-of select="$label"/> over <value-of select="$limit"/></assert>
    </rule>
  </pattern>
</schema>
