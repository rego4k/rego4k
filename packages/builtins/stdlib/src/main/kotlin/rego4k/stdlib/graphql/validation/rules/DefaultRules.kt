package rego4k.stdlib.graphql.validation.rules

import rego4k.stdlib.graphql.validation.Rule
import rego4k.stdlib.graphql.validation.rules.arguments.KnownArgumentNames
import rego4k.stdlib.graphql.validation.rules.arguments.ProvidedRequiredArguments
import rego4k.stdlib.graphql.validation.rules.arguments.UniqueArgumentNames
import rego4k.stdlib.graphql.validation.rules.directives.KnownDirectives
import rego4k.stdlib.graphql.validation.rules.directives.UniqueDirectivesPerLocation
import rego4k.stdlib.graphql.validation.rules.fields.FieldsOnCorrectType
import rego4k.stdlib.graphql.validation.rules.fields.MaxIntrospectionDepth
import rego4k.stdlib.graphql.validation.rules.fields.ScalarLeafs
import rego4k.stdlib.graphql.validation.rules.fragments.FragmentsOnCompositeTypes
import rego4k.stdlib.graphql.validation.rules.fragments.KnownFragmentNames
import rego4k.stdlib.graphql.validation.rules.fragments.NoFragmentCycles
import rego4k.stdlib.graphql.validation.rules.fragments.NoUnusedFragments
import rego4k.stdlib.graphql.validation.rules.fragments.PossibleFragmentSpreads
import rego4k.stdlib.graphql.validation.rules.fragments.UniqueFragmentNames
import rego4k.stdlib.graphql.validation.rules.operations.KnownRootType
import rego4k.stdlib.graphql.validation.rules.operations.LoneAnonymousOperation
import rego4k.stdlib.graphql.validation.rules.operations.SingleFieldSubscriptions
import rego4k.stdlib.graphql.validation.rules.operations.UniqueOperationNames
import rego4k.stdlib.graphql.validation.rules.overlaps.OverlappingFieldsCanBeMerged
import rego4k.stdlib.graphql.validation.rules.types.KnownTypeNames
import rego4k.stdlib.graphql.validation.rules.values.UniqueInputFieldNames
import rego4k.stdlib.graphql.validation.rules.values.ValuesOfCorrectType
import rego4k.stdlib.graphql.validation.rules.variables.NoUndefinedVariables
import rego4k.stdlib.graphql.validation.rules.variables.NoUnusedVariables
import rego4k.stdlib.graphql.validation.rules.variables.UniqueVariableNames
import rego4k.stdlib.graphql.validation.rules.variables.VariablesAreInputTypes
import rego4k.stdlib.graphql.validation.rules.variables.VariablesInAllowedPosition

/** The rules of gqlparser's `NewDefaultRules`, which OPA uses. */
internal val defaultRules = listOf(
    FieldsOnCorrectType, FragmentsOnCompositeTypes, KnownArgumentNames, KnownDirectives, KnownFragmentNames, KnownRootType,
    KnownTypeNames, LoneAnonymousOperation, MaxIntrospectionDepth, NoFragmentCycles, NoUndefinedVariables, NoUnusedFragments,
    NoUnusedVariables, OverlappingFieldsCanBeMerged, PossibleFragmentSpreads, ProvidedRequiredArguments, ScalarLeafs,
    SingleFieldSubscriptions, UniqueArgumentNames, UniqueDirectivesPerLocation, UniqueFragmentNames, UniqueInputFieldNames,
    UniqueOperationNames, UniqueVariableNames, ValuesOfCorrectType, VariablesAreInputTypes, VariablesInAllowedPosition,
)
