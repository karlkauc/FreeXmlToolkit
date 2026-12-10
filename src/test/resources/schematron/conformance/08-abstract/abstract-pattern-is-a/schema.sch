<?xml version="1.0" encoding="UTF-8"?>
<schema xmlns="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt3">
  <pattern abstract="true" id="positive">
    <rule context="$element">
      <assert test="number($attribute) gt 0"><name/>/<value-of select="name($attribute)"/> must be positive (<value-of select="$label"/>)</assert>
    </rule>
  </pattern>
  <pattern is-a="positive" id="qty">
    <param name="element" value="item"/>
    <param name="attribute" value="@qty"/>
    <param name="label" value="'quantity'"/>
  </pattern>
  <pattern is-a="positive" id="price">
    <param name="element" value="item"/>
    <param name="attribute" value="@price"/>
    <param name="label" value="'price'"/>
  </pattern>
</schema>
