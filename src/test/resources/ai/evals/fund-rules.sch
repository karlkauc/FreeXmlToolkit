<?xml version="1.0" encoding="UTF-8"?>
<!-- Rules of the AI evaluation set, on the synthetic FundsXML document. -->
<sch:schema xmlns:sch="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt2">
    <sch:let name="tolerance" value="0.01"/>
    <sch:pattern id="weights">
        <sch:rule context="Portfolio/Positions/Position">
            <sch:let name="fundValue"
                     value="number(ancestor::Fund/FundDynamicData/TotalAssetValues/TotalAssetValue[1]/TotalNetAssetValue/Amount[1])"/>
            <sch:let name="expected" value="number(TotalValue/Amount[1]) div $fundValue * 100"/>
            <sch:assert test="abs(number(TotalPercentage) - $expected) le $tolerance" diagnostics="weight-basis">
                Das Gewicht der Position <sch:value-of select="UniqueID"/> ist <sch:value-of select="TotalPercentage"/> %,
                erwartet werden <sch:value-of select="format-number($expected, '0.0000')"/> %.
            </sch:assert>
        </sch:rule>
    </sch:pattern>
    <sch:pattern id="prices">
        <sch:rule context="ShareClass/Prices/Price[SubscriptionPrice]">
            <sch:assert test="number(SubscriptionPrice) ge number(NavPrice)">
                Der Ausgabepreis darf nicht unter dem Nettoinventarwert je Anteil (<sch:value-of select="NavPrice"/>) liegen.
            </sch:assert>
        </sch:rule>
    </sch:pattern>
    <sch:diagnostics>
        <sch:diagnostic id="weight-basis">Das Gewicht ist der Wert der Position in Fondswährung, geteilt durch das
            Nettofondsvermögen, mal 100.</sch:diagnostic>
    </sch:diagnostics>
</sch:schema>
