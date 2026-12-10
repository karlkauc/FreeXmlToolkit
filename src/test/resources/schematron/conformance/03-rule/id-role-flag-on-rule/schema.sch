<?xml version="1.0" encoding="UTF-8"?>
<schema xmlns="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt3">
  <pattern>
    <!-- a rule's role and flag belong to the rule (svrl:fired-rule), not to its checks -->
    <rule id="r1" context="order" role="warning" flag="rule-flag">
      <assert test="@id">Missing id</assert>
    </rule>
  </pattern>
</schema>
