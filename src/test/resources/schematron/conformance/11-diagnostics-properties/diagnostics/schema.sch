<?xml version="1.0" encoding="UTF-8"?>
<schema xmlns="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt3">
  <pattern>
    <rule context="order">
      <assert test="number(@total) ge 0" diagnostics="d-total">Negative total</assert>
      <assert test="@id" diagnostics="d-id d-hint">Missing id</assert>
      <report test="count(item) gt 1" diagnostics="d-count">Several items</report>
    </rule>
  </pattern>
  <diagnostics>
    <diagnostic id="d-total">The total is <value-of select="@total"/> on <name/>.</diagnostic>
    <diagnostic id="d-id">Order number <value-of select="count(preceding-sibling::order) + 1"/> has no id.</diagnostic>
    <diagnostic id="d-hint" xml:lang="de">Bitte eine <emph>id</emph> vergeben.</diagnostic>
    <diagnostic id="d-count"><value-of select="count(item)"/> items</diagnostic>
    <diagnostic id="d-unused">Never shown</diagnostic>
  </diagnostics>
</schema>
