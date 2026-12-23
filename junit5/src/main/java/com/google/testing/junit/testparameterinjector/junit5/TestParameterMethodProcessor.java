/*
 * Copyright 2021 Google Inc.
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use this file except
 * in compliance with the License. You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software distributed under the License
 * is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express
 * or implied. See the License for the specific language governing permissions and limitations under
 * the License.
 */

package com.google.testing.junit.testparameterinjector.junit5;

import static com.google.common.base.Preconditions.checkArgument;
import static com.google.common.base.Preconditions.checkNotNull;
import static com.google.common.base.Preconditions.checkState;
import static com.google.common.base.Verify.verify;
import static com.google.testing.junit.testparameterinjector.junit5.TestParameterInjectorSharedUtils.enclosingInstanceParameterCount;
import static java.lang.annotation.RetentionPolicy.RUNTIME;

import com.google.auto.value.AutoAnnotation;
import com.google.auto.value.AutoValue;
import com.google.auto.value.extension.memoized.Memoized;
import com.google.common.base.Optional;
import com.google.common.base.Throwables;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.google.common.cache.CacheLoader;
import com.google.common.cache.LoadingCache;
import com.google.common.collect.ContiguousSet;
import com.google.common.collect.DiscreteDomain;
import com.google.common.collect.FluentIterable;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.Lists;
import com.google.common.collect.Ordering;
import com.google.common.collect.Range;
import com.google.common.primitives.Primitives;
import com.google.common.reflect.TypeToken;
import com.google.common.util.concurrent.UncheckedExecutionException;
import com.google.testing.junit.testparameterinjector.junit5.TestInfo.TestInfoParameter;
import com.google.testing.junit.testparameterinjector.junit5.TestParameterInjectorSharedUtils.JavaCompatibilityExecutable;
import com.google.testing.junit.testparameterinjector.junit5.TestParameterInjectorSharedUtils.JavaCompatibilityParameter;
import com.google.testing.junit.testparameterinjector.junit5.TestParameterValuesProvider.Context;
import com.google.testing.junit.testparameterinjector.junit5.TestParameter.DefaultTestParameterValuesProvider;
import com.google.testing.junit.testparameterinjector.junit5.TestParameter.TestParameterValuesProvider;
import java.io.Serializable;
import java.lang.annotation.Annotation;
import java.lang.annotation.Retention;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutionException;
import javax.annotation.Nullable;

/**
 * {@code TestMethodProcessor} implementation for supporting the {@link TestParameter} annotation.
 */
@SuppressWarnings("KotlinInternal")
class TestParameterMethodProcessor implements TestMethodProcessor {

  private final Cache<ParameterValuesCacheKey, List<List<TestParameterValueHolder>>>
      parameterValuesCache = CacheBuilder.newBuilder().maximumSize(1000).build();
  private final LoadingCache<Class<?>, ImmutableList<Method>> methodsIncludingParentsSortedCache =
      CacheBuilder.newBuilder()
          .maximumSize(1000)
          .build(
              CacheLoader.from(
                  TestParameterMethodProcessor::calculateMethodsIncludingParentsSorted));
  // The following two caches store isValidAndContainsRelevantAnnotations() per method and per
  // constructor, which is checked for every test. getParameterAnnotations() parses the annotations
  // again on every call.
  private final LoadingCache<Method, Boolean> methodHasTestParameterOnEveryParameterCache =
      CacheBuilder.newBuilder()
          .maximumSize(1000)
          .build(
              CacheLoader.from(method ->
                  isValidAndContainsRelevantAnnotations(method.getParameterAnnotations())));
  private final LoadingCache<Constructor<?>, Boolean>
      constructorHasTestParameterOnEveryParameterCache =
          CacheBuilder.newBuilder()
              .maximumSize(1000)
              .build(
                  CacheLoader.from(constructor ->
                      isValidAndContainsRelevantAnnotations(
                          JavaCompatibilityExecutable.create(constructor)
                              .getParameterAnnotations())));

  /** Calculates the cartesian product of all relevant @TestParameter values. */
  @Override
  public List<TestInfo> calculateTestInfos(TestInfo originalTest) {
    List<List<TestParameterValueHolder>> parameterValuesForMethod =
        getParameterValuesForMethod(
            originalTest.getMethod(),
            originalTest.getTestClass(),
            originalTest.getEnclosingTestClasses());

    if (parameterValuesForMethod.isEmpty()) {
      // This test is not parameterized
      return ImmutableList.of(originalTest);
    }

    int methodIndex =
        strictIndexOf(
            getMethodsIncludingParentsSorted(originalTest.getTestClass()),
            originalTest.getMethod());
    ImmutableList.Builder<TestInfo> testInfos = ImmutableList.builder();
    for (int parametersIndex = 0;
        parametersIndex < parameterValuesForMethod.size();
        ++parametersIndex) {
      List<TestParameterValueHolder> testParameterValues =
          parameterValuesForMethod.get(parametersIndex);
      testInfos.add(
          originalTest
              .withExtraParameters(
                  FluentIterable.from(testParameterValues)
                      .transform(param ->
                          TestInfoParameter.create(
                              param.toTestNameString(), param.unwrappedValue(), param.valueIndex()))
                      .toList())
              .withExtraAnnotation(
                  TestIndexHolderFactory.create(
                      methodIndex, parametersIndex, originalTest.getTestClass().getName())));
    }

    return testInfos.build();
  }

  @Override
  public ExecutableValidationResult validateConstructor(Constructor<?> constructor) {
    return validateAnnotations(JavaCompatibilityExecutable.create(constructor));
  }

  @Override
  public ExecutableValidationResult validateTestMethod(Method testMethod, Class<?> testClass) {
    return validateAnnotations(JavaCompatibilityExecutable.create(testMethod));
  }

  @Override
  public Optional<List<Object>> maybeGetConstructorParameters(
      Constructor<?> constructor, TestInfo testInfo) {
    if (constructorHasTestParameterOnEveryParameterCache.getUnchecked(constructor)) {
      TestIndexHolder testIndexHolder = testInfo.getAnnotation(TestIndexHolder.class);
      List<Object> parameters =
          FluentIterable.from(getParameterValuesForTest(testIndexHolder, testInfo))
              .filter(p -> p.origin() == Origin.CONSTRUCTOR_PARAMETER)
              .transform(TestParameterValueHolder::unwrappedValue)
              .copyInto(new ArrayList<>());
      if (TestParameterInjectorInternalUtils.isKotlinClass(constructor.getDeclaringClass())) {
        parameters =
            KotlinHooksForTestParameterInjectorImpl.INSTANCE.adaptParametersForJvmCall(
                JavaCompatibilityExecutable.create(constructor), parameters);
      }
      return Optional.of(parameters);
    } else {
      return Optional.absent();
    }
  }

  @Override
  public Optional<List<Object>> maybeGetTestMethodParameters(TestInfo testInfo) {
    Method testMethod = testInfo.getMethod();
    if (methodHasTestParameterOnEveryParameterCache.getUnchecked(testMethod)) {
      TestIndexHolder testIndexHolder = testInfo.getAnnotation(TestIndexHolder.class);
      List<Object> parameters =
          FluentIterable.from(getParameterValuesForTest(testIndexHolder, testInfo))
              .filter(p -> p.origin() == Origin.METHOD_PARAMETER)
              .transform(TestParameterValueHolder::unwrappedValue)
              .copyInto(new ArrayList<>());
      if (TestParameterInjectorInternalUtils.isKotlinClass(testMethod.getDeclaringClass())) {
        parameters =
            KotlinHooksForTestParameterInjectorImpl.INSTANCE.adaptParametersForJvmCall(
                JavaCompatibilityExecutable.create(testMethod), parameters);
      }
      return Optional.of(parameters);
    } else {
      return Optional.absent();
    }
  }

  @Override
  public void postProcessTestInstance(Object testInstance, TestInfo testInfo) {
    injectFieldValuesForClass(testInstance, testInfo.getTestClass(), testInfo);
  }

  @Override
  public void postProcessEnclosingTestInstance(
      Object enclosingInstance, Class<?> enclosingClass, TestInfo testInfo) {
    injectFieldValuesForClass(enclosingInstance, enclosingClass, testInfo);
  }

  private void injectFieldValuesForClass(
      Object testInstance, Class<?> fieldOwnerClass, TestInfo testInfo) {
    TestIndexHolder testIndexHolder = testInfo.getAnnotation(TestIndexHolder.class);
    if (testIndexHolder != null) {
      injectFieldValues(
          testInstance, fieldOwnerClass, getParameterValuesForTest(testIndexHolder, testInfo));
    }
  }

  /**
   * Sets all {@link Origin#FIELD} values owned by {@code fieldOwnerClass} from the given list on
   * {@code testInstance}. Ownership filtering is relevant for JUnit5 {@code @Nested} test classes,
   * where enclosing outer class instances are injected separately from the inner test instance.
   */
  private static void injectFieldValues(
      Object testInstance,
      Class<?> fieldOwnerClass,
      List<TestParameterValueHolder> parameterValues) {
    checkArgument(
        fieldOwnerClass.isInstance(testInstance),
        "Expected %s to be an instance of %s",
        testInstance,
        fieldOwnerClass.getName());
    try {
      List<TestParameterValueHolder> remainingTestParameterValuesForFieldInjection =
          FluentIterable.from(parameterValues)
              .filter(p ->
                  p.origin() == Origin.FIELD && p.fieldOwnerClass().get().equals(fieldOwnerClass))
              .copyInto(new ArrayList<>());

      for (Field declaredField :
          FluentIterable.from(listWithParents(fieldOwnerClass))
              .transformAndConcat(c -> Arrays.asList(c.getDeclaredFields()))
              .toList()) {
        for (TestParameterValueHolder testParameterValue :
            remainingTestParameterValuesForFieldInjection) {
          if (declaredField.isAnnotationPresent(TestParameter.class)) {
            if (!declaredField.getName().equals(testParameterValue.paramName().get())) {
              // names don't match
              continue;
            }
            declaredField.setAccessible(true);
            Object fieldValue = testParameterValue.unwrappedValue();
            if (TestParameterInjectorInternalUtils.isKotlinClass(
                declaredField.getDeclaringClass())) {
              fieldValue =
                  KotlinHooksForTestParameterInjectorImpl.INSTANCE.adaptFieldValueForJvmSet(
                      declaredField, fieldValue);
            }
            declaredField.set(testInstance, fieldValue);
            remainingTestParameterValuesForFieldInjection.remove(testParameterValue);
            break;
          }
        }
      }
    } catch (IllegalAccessException e) {
      throw new RuntimeException(e);
    }
  }

  private static ExecutableValidationResult validateAnnotations(
      JavaCompatibilityExecutable executable) {
    if (containsRelevantAnnotation(executable.getParameterAnnotations())) {
      int parameterIndex = 0;
      for (Annotation[] annotationsOnParameter : executable.getParameterAnnotations()) {
        boolean hasTestParameter =
            FluentIterable.from(annotationsOnParameter)
                .anyMatch(annotation -> annotation instanceof TestParameter);
        if (!hasTestParameter) {
          return ExecutableValidationResult.validated(
              new IllegalArgumentException(
                  String.format(
                      "%s has at least one parameter annotated with @TestParameter, but"
                          + " parameter number %d is not annotated with @TestParameter.",
                      executable.getHumanReadableNameSummary(), parameterIndex + 1)));
        }
        parameterIndex++;
      }
      return ExecutableValidationResult.valid();
    } else {
      // This method has no relevant @TestParameter annotations, and therefore its parameters are
      // not handled by this processor.
      return ExecutableValidationResult.notValidated();
    }
  }

  private static Optional<ImmutableList<TestParameterValue>> getExplicitValuesFromAnnotation(
      AnnotationWithMetadata annotationWithMetadata) {
    TestParameter annotation = annotationWithMetadata.annotation();

    boolean valueIsSet = annotation.value().length > 0;
    Class<? extends TestParameterValuesProvider> valuesProvider = annotation.valuesProvider();
    boolean valuesProviderIsSet = !valuesProvider.equals(DefaultTestParameterValuesProvider.class);
    checkState(
        !(valueIsSet && valuesProviderIsSet),
        "It is not allowed to specify both value and valuesProvider on annotation %s",
        annotation);

    if (valueIsSet) {
      return Optional.of(
          FluentIterable.from(annotation.value())
              .transform(v ->
                  TestParameterValue.maybeWrap(
                      parseStringValue(v, annotationWithMetadata.paramType())))
              .toList());
    } else if (valuesProviderIsSet) {
      return Optional.of(
          TestParameterValue.maybeWrapList(
              getValuesFromProvider(valuesProvider, annotationWithMetadata.context())));
    } else {
      return Optional.absent();
    }
  }

  /**
   * Returns the obvious values for the given parameter type (e.g. true and false for a boolean), or
   * throws an exception if the given type has no obvious values.
   */
  private static ImmutableList<TestParameterValue> getObviousValuesForParameterClass(
      Class<?> parameterClass) {
    if (Enum.class.isAssignableFrom(parameterClass)) {
      return TestParameterValue.maybeWrapList(
          Arrays.asList((Object[]) parameterClass.asSubclass(Enum.class).getEnumConstants()));
    } else if (Primitives.wrap(parameterClass).equals(Boolean.class)) {
      return TestParameterValue.maybeWrapList(Arrays.asList(false, true));
    } else {
      throw new IllegalStateException(
          String.format(
              "A @TestParameter without values can only be placed at an enum or a boolean, but"
                  + " was placed by a %s",
              parameterClass));
    }
  }

  private static Object parseStringValue(String value, Type parameterType) {
    Class<?> parameterClass = TypeToken.of(parameterType).getRawType();
    if (parameterClass.equals(String.class)) {
      return value.equals("null") ? null : value;
    } else if (Enum.class.isAssignableFrom(parameterClass)) {
      return value.equals("null") ? null : ParameterValueParsing.parseEnum(value, parameterClass);
    } else {
      return ParameterValueParsing.parseYamlStringToJavaType(value, parameterType);
    }
  }

  private static List<Object> getValuesFromProvider(
      Class<? extends TestParameterValuesProvider> valuesProvider,
      GenericParameterContext context) {
    try {
      Constructor<? extends TestParameterValuesProvider> constructor =
          valuesProvider.getDeclaredConstructor();
      constructor.setAccessible(true);
      TestParameterValuesProvider instance = constructor.newInstance();
      if (instance
          instanceof com.google.testing.junit.testparameterinjector.junit5.TestParameterValuesProvider) {
        return new ArrayList<>(
            ((com.google.testing.junit.testparameterinjector.junit5.TestParameterValuesProvider) instance)
                .provideValues(new Context(context)));
      } else {
        return new ArrayList<>(instance.provideValues());
      }
    } catch (NoSuchMethodException e) {
      if (!Modifier.isStatic(valuesProvider.getModifiers()) && valuesProvider.isMemberClass()) {
        throw new IllegalStateException(
            String.format(
                "Could not find a no-arg constructor for %s, probably because it is a not-static"
                    + " inner class. You can fix this by making %s static.",
                valuesProvider.getSimpleName(), valuesProvider.getSimpleName()),
            e);
      } else {
        throw new IllegalStateException(
            String.format(
                "Could not find a no-arg constructor for %s.", valuesProvider.getSimpleName()),
            e);
      }
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException(e);
    } catch (Exception e) {
      // Catch any unchecked exception that may come from `provideValues(Context)`
      if (e instanceof RuntimeException) {
        throw (RuntimeException) e;
      } else {
        throw new IllegalStateException(e);
      }
    }
  }

  private static boolean containsRelevantAnnotation(Annotation[][] annotations) {
    return FluentIterable.from(annotations)
        .transformAndConcat(Arrays::asList)
        .anyMatch(annotation -> annotation instanceof TestParameter);
  }

  private static boolean isValidAndContainsRelevantAnnotations(Annotation[][] annotationsList) {
    return annotationsList.length > 0
        && FluentIterable.from(annotationsList)
            .allMatch(annotations ->
                FluentIterable.from(annotations)
                    .anyMatch(annotation -> annotation instanceof TestParameter));
  }

  private List<TestParameterValueHolder> getParameterValuesForTest(
      TestIndexHolder testIndexHolder, TestInfo testInfo) {
    Class<?> testClass = testInfo.getTestClass();
    verify(
        testIndexHolder.testClassName().equals(testClass.getName()),
        "The class for which the given annotation was created (%s) is not the same as the test"
            + " class that this runner is handling (%s)",
        testIndexHolder.testClassName(),
        testClass.getName());
    Method testMethod =
        getMethodsIncludingParentsSorted(testClass).get(testIndexHolder.methodIndex());
    return getParameterValuesForMethod(testMethod, testClass, testInfo.getEnclosingTestClasses())
        .get(testIndexHolder.parametersIndex());
  }

  private List<List<TestParameterValueHolder>> getParameterValuesForMethod(
      Method method, Class<?> testClass, ImmutableList<Class<?>> enclosingTestClasses) {
    try {
      return parameterValuesCache.get(
          ParameterValuesCacheKey.create(method, testClass, enclosingTestClasses),
          () -> {
            Constructor<?> constructor =
                TestParameterInjectorInternalUtils.getOnlyConstructor(testClass);
            JavaCompatibilityExecutable constructorExecutable =
                JavaCompatibilityExecutable.create(constructor);
            JavaCompatibilityExecutable methodExecutable =
                JavaCompatibilityExecutable.create(method);

            // Explicitly fail tests using @TestParameters with @TestParameter on a param as well.
            // It doesn't make sense to combine the two because there is no way to apply the
            // contracts simultaneously.
            if (methodExecutable.isAnnotationPresent(TestParameters.class)) {
              if (containsRelevantAnnotation(methodExecutable.getParameterAnnotations())) {
                throw new IllegalStateException(
                    String.format(
                        "Method %s is annotated with @TestParameters and has a @TestParameter"
                            + " annotated method parameter. This is not supported.",
                        methodExecutable.getName()));
              }
            }

            // The values that are set on the test instance (as opposed to passed to the test
            // method).
            ImmutableList<AnnotationWithMetadata> constructorAnnotations =
                getAnnotationWithMetadataListWithType(constructorExecutable, testClass);
            List<List<TestParameterValueHolder>> testInstanceValueCombinations;
            if (enclosingInstanceParameterCount(constructor) > 0
                && hasKotlinDefaultParameters(constructorExecutable)) {
              checkState(
                  !enclosingTestClasses.isEmpty(),
                  "%s: Expected at least one enclosing test class when evaluating Kotlin default"
                      + " parameter values",
                  testClass.getName());
              // Only relevant for JUnit5 @Nested classes: The Kotlin default parameter values of an
              // inner class constructor are evaluated on an enclosing instance, so they may depend
              // on @TestParameter fields of enclosing classes. This means that they have to be
              // calculated separately for each combination of those enclosing field values.
              ImmutableList.Builder<List<TestParameterValueHolder>> testInstanceBuilder =
                  ImmutableList.builder();
              List<List<TestParameterValueHolder>> ownFieldCombinations =
                  Lists.cartesianProduct(getFieldValueHoldersForClass(testClass));
              for (List<TestParameterValueHolder> enclosingFieldValues :
                  Lists.cartesianProduct(getEnclosingFieldValueHolders(enclosingTestClasses))) {
                testInstanceBuilder.addAll(
                    cartesianCombine(
                        cartesianCombine(
                            ImmutableList.of(enclosingFieldValues), ownFieldCombinations),
                        calculateCartesianValueCombinations(
                            constructorExecutable,
                            constructorAnnotations,
                            Origin.CONSTRUCTOR_PARAMETER,
                            createEnclosingInstance(enclosingTestClasses, enclosingFieldValues))));
              }
              testInstanceValueCombinations = testInstanceBuilder.build();
            } else {
              testInstanceValueCombinations =
                  cartesianCombine(
                      Lists.cartesianProduct(getFieldValueHolders(testClass, enclosingTestClasses)),
                      calculateCartesianValueCombinations(
                          constructorExecutable,
                          constructorAnnotations,
                          Origin.CONSTRUCTOR_PARAMETER,
                          /* testInstance= */ null));
            }

            ImmutableList<AnnotationWithMetadata> methodAnnotations =
                getAnnotationWithMetadataListWithType(methodExecutable, testClass);
            if (!hasKotlinDefaultParameters(methodExecutable)) {
              // Shortcut: No need to create a test instance if values are not specified via Kotlin
              // default parameters.
              return cartesianCombine(
                  testInstanceValueCombinations,
                  calculateCartesianValueCombinations(
                      methodExecutable,
                      methodAnnotations,
                      Origin.METHOD_PARAMETER,
                      /* testInstance= */ null));
            }

            // The default parameter values of the test method are evaluated on a test instance, so
            // they may depend on the field and constructor parameter values. This means that they
            // have to be calculated separately for each combination of those values.
            ImmutableList.Builder<List<TestParameterValueHolder>> resultBuilder =
                ImmutableList.builder();
            for (List<TestParameterValueHolder> testInstanceValues :
                testInstanceValueCombinations) {
              resultBuilder.addAll(
                  cartesianCombine(
                      ImmutableList.of(testInstanceValues),
                      calculateCartesianValueCombinations(
                          methodExecutable,
                          methodAnnotations,
                          Origin.METHOD_PARAMETER,
                          createTestInstance(
                              testClass, enclosingTestClasses, testInstanceValues))));
            }
            return resultBuilder.build();
          });
    } catch (ExecutionException | UncheckedExecutionException e) {
      Throwables.throwIfUnchecked(e.getCause());
      throw new RuntimeException(e);
    }
  }

  /**
   * Returns every concatenation of a combination in {@code firstCombinations} with a combination in
   * {@code secondCombinations}.
   */
  private static List<List<TestParameterValueHolder>> cartesianCombine(
      List<List<TestParameterValueHolder>> firstCombinations,
      List<List<TestParameterValueHolder>> secondCombinations) {
    ImmutableList.Builder<List<TestParameterValueHolder>> resultBuilder = ImmutableList.builder();
    for (List<TestParameterValueHolder> firstCombination : firstCombinations) {
      for (List<TestParameterValueHolder> secondCombination : secondCombinations) {
        resultBuilder.add(
            ImmutableList.<TestParameterValueHolder>builder()
                .addAll(firstCombination)
                .addAll(secondCombination)
                .build());
      }
    }
    return resultBuilder.build();
  }

  private ImmutableList<ImmutableList<TestParameterValueHolder>> getFieldValueHolders(
      Class<?> testClass, ImmutableList<Class<?>> enclosingTestClasses) {
    return ImmutableList.<ImmutableList<TestParameterValueHolder>>builder()
        .addAll(getEnclosingFieldValueHolders(enclosingTestClasses))
        .addAll(getFieldValueHoldersForClass(testClass))
        .build();
  }

  private static ImmutableList<ImmutableList<TestParameterValueHolder>>
      getEnclosingFieldValueHolders(ImmutableList<Class<?>> enclosingTestClasses) {
    ImmutableList.Builder<ImmutableList<TestParameterValueHolder>> resultBuilder =
        ImmutableList.builder();
    // Relevant for JUnit5 @Nested tests, which can have @TestParameter fields on enclosing outer
    // classes.
    for (Class<?> enclosingClass : enclosingTestClasses) {
      resultBuilder.addAll(getFieldValueHoldersForClass(enclosingClass));
    }
    return resultBuilder.build();
  }

  private static ImmutableList<ImmutableList<TestParameterValueHolder>>
      getFieldValueHoldersForClass(Class<?> ownerClass) {
    ImmutableList.Builder<AnnotationWithMetadata> annotationsBuilder = ImmutableList.builder();
    for (Class<?> declaringClass : listWithParents(ownerClass)) {
      List<AnnotationWithMetadata> classAnnotations =
          FluentIterable.from(declaringClass.getDeclaredFields())
              .transformAndConcat(field ->
                  maybeGetTestParameter(field.getAnnotations())
                      .transform(annotation ->
                          AnnotationWithMetadata.withMetadata(
                              annotation,
                              field.getGenericType(),
                              Optional.of(field.getName()),
                              GenericParameterContext.create(field, ownerClass)))
                      .asSet())
              .toList();
      if (!classAnnotations.isEmpty()
          && TestParameterInjectorInternalUtils.isKotlinClass(declaringClass)) {
        classAnnotations =
            applyKotlinDuplicateAnnotationWorkaround(classAnnotations, declaringClass);
      }
      annotationsBuilder.addAll(classAnnotations);
    }

    return calculateTestParameterValueList(
        annotationsBuilder.build(),
        Origin.FIELD,
        /* fieldOwnerClass= */ Optional.of(ownerClass),
        /* executable= */ Optional.absent());
  }

  /**
   * Hack to fix a 2025 Kotlin change that causes the field/parameter of a primary constructor to
   * get its annotation on both the field and the constructor parameter.
   *
   * <p>Example:
   *
   * {@snippet :
   *   @RunWith(TestParameterInjector::class)
   *   class ExampleTest(@TestParameter private val isEnabled: Boolean)
   * }
   *
   * In this heuristic, we look for fields with the same name and type as a constructor parameter.
   * If we find one, we assume it's the same parameter, and drop it.
   *
   * <p>For more info, see: https://github.com/google/TestParameterInjector/issues/49
   */
  private static List<AnnotationWithMetadata> applyKotlinDuplicateAnnotationWorkaround(
      List<AnnotationWithMetadata> fieldAnnotations, Class<?> declaringClass) {
    ImmutableList.Builder<AnnotationWithMetadata> constructorAnnotationsBuilder =
        ImmutableList.builder();
    for (Constructor<?> constructor :
        TestParameterInjectorInternalUtils.getAllConstructors(declaringClass)) {
      JavaCompatibilityExecutable constructorExecutable =
          JavaCompatibilityExecutable.create(constructor);
      if (!containsRelevantAnnotation(constructorExecutable.getParameterAnnotations())) {
        continue;
      }
      Optional<ImmutableList<String>> maybeNamesFromKotlin =
          KotlinHooksForTestParameterInjectorImpl.INSTANCE.getParameterNames(constructorExecutable);
      for (JavaCompatibilityParameter parameter :
          constructorExecutable.getParametersWithFallback(maybeNamesFromKotlin)) {
        if (parameter.getAnnotation(TestParameter.class) != null) {
          constructorAnnotationsBuilder.add(
              AnnotationWithMetadata.fromAnnotatedParameter(parameter, declaringClass));
        }
      }
    }

    ImmutableList<AnnotationWithMetadata> constructorAnnotations =
        constructorAnnotationsBuilder.build();
    if (constructorAnnotations.isEmpty()) {
      return fieldAnnotations;
    }

    ImmutableList.Builder<AnnotationWithMetadata> resultBuilder = ImmutableList.builder();
    for (AnnotationWithMetadata fieldAnnotation : fieldAnnotations) {
      List<AnnotationWithMetadata> matchingConstructorAnnotations =
          FluentIterable.from(constructorAnnotations)
              .filter(constructorAnnotation ->
                  fieldAnnotation.annotation().equals(constructorAnnotation.annotation())
                      && fieldAnnotation
                          .paramRawType()
                          .equals(constructorAnnotation.paramRawType()))
              .toList();

      if (matchingConstructorAnnotations.isEmpty()) {
        // Most common case: No suspect fields/parameters.
        resultBuilder.add(fieldAnnotation);
      } else {
        if (matchingConstructorAnnotations.get(0).paramName().isPresent()) {
          if (FluentIterable.from(matchingConstructorAnnotations)
              .filter(constructorAnnotation ->
                  fieldAnnotation.paramName().equals(constructorAnnotation.paramName()))
              .isEmpty()) {
            // No suspect fields/parameters because their names don't match.
            resultBuilder.add(fieldAnnotation);
          } else {
            // Skip this field because it has the same name + type as a constructor
            // parameter. Therefore, it is almost certainly an artefact of the Kotlin-Java
            // translation of a field+parameter in the primary constructor..
          }
        } else {
          // This field has the same type as a constructor parameter, but this code was built
          // without parameter names, so it may or may not be the same parameter.
          throw new RuntimeException(
              String.format(
                  "%s: Found a Kotlin field (%s) and constructor parameter with the same type. This"
                      + " may be an artefact of the Kotlin-Java translation of a field+parameter in"
                      + " the primary constructor. However, TestParameterInjector needs to be built"
                      + " with access to parameter names to be able to confirm.\n"
                      + "\n"
                      + "To fix this error, either:\n"
                      + "  - Use `@param:TestParameter` instead of `@TestParameter` on the primary"
                      + " constructor parameter.\n"
                      + "  - Build this test with the `-parameters` compiler option. In  Maven, you"
                      + " do this by adding <javaParameters>true</javaParameters> to the"
                      + " kotlin-maven-plugin's configuration.",
                  declaringClass.getSimpleName(), fieldAnnotation.paramName().get()));
        }
      }
    }

    return resultBuilder.build();
  }

  private static ImmutableList<ImmutableList<TestParameterValueHolder>>
      calculateTestParameterValueList(
          List<AnnotationWithMetadata> annotationWithMetadatas,
          Origin origin,
          Optional<Class<?>> fieldOwnerClass,
          Optional<JavaCompatibilityExecutable> executable) {
    return FluentIterable.from(annotationWithMetadatas)
        .transform(annotationWithMetadata ->
            toValueHolders(
                annotationWithMetadata,
                getExplicitValuesFromAnnotation(annotationWithMetadata)
                    .or(() ->
                        getObviousValuesForParameterClass(annotationWithMetadata.paramRawType())),
                origin,
                fieldOwnerClass,
                executable))
        .toList();
  }

  /**
   * Returns all combinations of values for the parameters of the given executable.
   *
   * <p>Each element of the returned list contains exactly one value for each parameter. This is the
   * cartesian product of the values of the individual parameters, except for Kotlin parameters with
   * a default value, which are allowed to depend on the parameters that precede them.
   *
   * @param testInstance the instance that Kotlin default parameter values should be evaluated on,
   *     or null if the given executable is a constructor or has no default parameter values. For
   *     the constructor of a JUnit5 {@code @Nested} class, this is the enclosing instance.
   */
  private static List<List<TestParameterValueHolder>> calculateCartesianValueCombinations(
      JavaCompatibilityExecutable executable,
      List<AnnotationWithMetadata> annotationWithMetadatas,
      Origin origin,
      @Nullable Object testInstance) {
    if (!isValidAndContainsRelevantAnnotations(executable.getParameterAnnotations())) {
      return ImmutableList.of(ImmutableList.of());
    }

    if (hasKotlinDefaultParameters(executable)) {
      return FluentIterable.from(
              KotlinHooksForTestParameterInjectorImpl.INSTANCE.extractValueCombinations(
                  testInstance,
                  executable,
                  /* getExplicitValuesByIndex= */ index ->
                      getExplicitValuesFromAnnotation(annotationWithMetadatas.get(index)),
                  /* getImplicitValuesByIndex= */ index ->
                      getObviousValuesForParameterClass(
                          annotationWithMetadatas.get(index).paramRawType())))
          .transform(combination -> toValueHolders(annotationWithMetadatas, combination, origin))
          .toList();
    } else {
      return Lists.cartesianProduct(
          calculateTestParameterValueList(
              annotationWithMetadatas,
              origin,
              /* fieldOwnerClass= */ Optional.absent(),
              Optional.of(executable)));
    }
  }

  /** Returns whether at least one parameter of the given executable has a Kotlin default value. */
  private static boolean hasKotlinDefaultParameters(JavaCompatibilityExecutable executable) {
    return isValidAndContainsRelevantAnnotations(executable.getParameterAnnotations())
        && TestParameterInjectorInternalUtils.isKotlinClass(executable.getDeclaringClass())
        && KotlinHooksForTestParameterInjectorImpl.INSTANCE.hasOptionalParameters(executable);
  }

  /**
   * Returns a new test instance with the given field and constructor parameter values, which is
   * only meant to be used for evaluating the default parameter values of a test method.
   */
  private static Object createTestInstance(
      Class<?> testClass,
      ImmutableList<Class<?>> enclosingTestClasses,
      List<TestParameterValueHolder> testInstanceValues) {
    Constructor<?> constructor = TestParameterInjectorInternalUtils.getOnlyConstructor(testClass);
    JavaCompatibilityExecutable constructorExecutable =
        JavaCompatibilityExecutable.create(constructor);
    checkState(
        constructorExecutable.getParameterTypes().length == 0
            || isValidAndContainsRelevantAnnotations(
                constructorExecutable.getParameterAnnotations()),
        "%s: Expected each constructor parameter to be annotated with @TestParameter",
        testClass.getName());

    List<Object> constructorParameters =
        FluentIterable.from(testInstanceValues)
            .filter(value -> value.origin() == Origin.CONSTRUCTOR_PARAMETER)
            .transform(TestParameterValueHolder::unwrappedValue)
            .copyInto(new ArrayList<>());
    if (TestParameterInjectorInternalUtils.isKotlinClass(constructor.getDeclaringClass())) {
      constructorParameters =
          KotlinHooksForTestParameterInjectorImpl.INSTANCE.adaptParametersForJvmCall(
              constructorExecutable, constructorParameters);
    }
    // Only relevant for JUnit5 @Nested classes, whose constructors take the enclosing outer
    // instance as an implicit leading parameter.
    if (enclosingInstanceParameterCount(constructor) > 0) {
      checkState(
          !enclosingTestClasses.isEmpty(),
          "%s: Expected at least one enclosing test class when evaluating Kotlin default parameter"
              + " values",
          testClass.getName());
      Object enclosingInstance = createEnclosingInstance(enclosingTestClasses, testInstanceValues);
      List<Object> argumentsWithEnclosing = new ArrayList<>(constructorParameters.size() + 1);
      argumentsWithEnclosing.add(enclosingInstance);
      argumentsWithEnclosing.addAll(constructorParameters);
      constructorParameters = argumentsWithEnclosing;
    }
    try {
      constructor.setAccessible(true);
      Object testInstance = constructor.newInstance(constructorParameters.toArray());
      injectFieldValues(testInstance, testClass, testInstanceValues);
      return testInstance;
    } catch (ReflectiveOperationException e) {
      throw new RuntimeException(e);
    }
  }

  /**
   * Instantiates {@code enclosingTestClasses} from outermost to innermost with their {@link
   * Origin#FIELD} values injected, returning the innermost enclosing instance. Only relevant for
   * JUnit5 {@code @Nested} classes.
   */
  private static Object createEnclosingInstance(
      ImmutableList<Class<?>> enclosingTestClasses,
      List<TestParameterValueHolder> testInstanceValues) {
    Object enclosingInstance = null;
    for (Class<?> enclosingClass : enclosingTestClasses) {
      checkState(
          !Modifier.isAbstract(enclosingClass.getModifiers()),
          "%s: Enclosing class cannot be abstract when evaluating Kotlin default parameter values",
          enclosingClass.getName());
      Constructor<?> constructor =
          TestParameterInjectorInternalUtils.getOnlyConstructor(enclosingClass);
      JavaCompatibilityExecutable constructorExecutable =
          JavaCompatibilityExecutable.create(constructor);
      checkState(
          constructorExecutable.getParameterTypes().length == 0,
          "%s: Enclosing class constructor must have no parameters when evaluating Kotlin default"
              + " parameter values",
          enclosingClass.getName());

      Object[] constructorArguments;
      if (enclosingInstanceParameterCount(constructor) > 0) {
        checkState(
            enclosingInstance != null,
            "%s: Missing enclosing instance when evaluating Kotlin default parameter values",
            enclosingClass.getName());
        constructorArguments = new Object[] {enclosingInstance};
      } else {
        constructorArguments = new Object[0];
      }
      try {
        constructor.setAccessible(true);
        enclosingInstance = constructor.newInstance(constructorArguments);
        injectFieldValues(enclosingInstance, enclosingClass, testInstanceValues);
      } catch (ReflectiveOperationException e) {
        throw new RuntimeException(e);
      }
    }
    return checkNotNull(enclosingInstance);
  }

  /** Converts a single combination of values (one per parameter) to value holders. */
  private static List<TestParameterValueHolder> toValueHolders(
      List<AnnotationWithMetadata> annotationWithMetadatas,
      List<IndexedTestParameterValue> combination,
      Origin origin) {
    verify(annotationWithMetadatas.size() == combination.size());
    ImmutableList.Builder<TestParameterValueHolder> resultBuilder = ImmutableList.builder();
    for (int parameterIndex = 0; parameterIndex < combination.size(); parameterIndex++) {
      IndexedTestParameterValue value = combination.get(parameterIndex);
      resultBuilder.add(
          TestParameterValueHolder.create(
              origin,
              /* fieldOwnerClass= */ Optional.absent(),
              value.getValue(),
              value.getIndexInValueList(),
              annotationWithMetadatas.get(parameterIndex).paramName()));
    }
    return resultBuilder.build();
  }

  private static ImmutableList<TestParameterValueHolder> toValueHolders(
      AnnotationWithMetadata annotationWithMetadata,
      List<TestParameterValue> allParameterValues,
      Origin origin,
      Optional<Class<?>> fieldOwnerClass,
      Optional<JavaCompatibilityExecutable> executable) {
    if (allParameterValues.isEmpty()) {
      // Not  using checkState() because class.getSimpleName() fails for some Android tests
      throw new IllegalStateException(
          String.format(
              "%s%s: The number of parameter values should not be 0"
                  + ", otherwise the parameter would cause the test to be skipped.",
              executable.transform(s -> s.getHumanReadableNameSummary() + ": ").or(""),
              annotationWithMetadata
                  .paramName()
                  .or(annotationWithMetadata.paramRawType().getSimpleName())));
    }
    return FluentIterable.from(
            ContiguousSet.create(
                Range.closedOpen(0, allParameterValues.size()), DiscreteDomain.integers()))
        .transform(valueIndex ->
            TestParameterValueHolder.create(
                origin,
                fieldOwnerClass,
                allParameterValues.get(valueIndex),
                valueIndex,
                annotationWithMetadata.paramName()))
        .toList();
  }

  private static ImmutableList<AnnotationWithMetadata> getAnnotationWithMetadataListWithType(
      JavaCompatibilityExecutable executable, Class<?> testClass) {
    if (!isValidAndContainsRelevantAnnotations(executable.getParameterAnnotations())) {
      return ImmutableList.of();
    }
    Optional<ImmutableList<String>> maybeNamesFromKotlin =
        TestParameterInjectorInternalUtils.isKotlinClass(executable.getDeclaringClass())
            ? KotlinHooksForTestParameterInjectorImpl.INSTANCE.getParameterNames(executable)
            : Optional.absent();

    return FluentIterable.from(executable.getParametersWithFallback(maybeNamesFromKotlin))
        .transform(parameter -> AnnotationWithMetadata.fromAnnotatedParameter(parameter, testClass))
        .toList();
  }

  private static Optional<TestParameter> maybeGetTestParameter(Annotation[] annotations) {
    return FluentIterable.from(annotations)
        .filter(annotation -> annotation.annotationType().equals(TestParameter.class))
        .transform(annotation -> (TestParameter) annotation)
        .first();
  }

  private <T> int strictIndexOf(List<T> haystack, T needle) {
    int index = haystack.indexOf(needle);
    checkArgument(index >= 0, "Could not find '%s' in %s", needle, haystack);
    return index;
  }

  private ImmutableList<Method> getMethodsIncludingParentsSorted(Class<?> clazz) {
    return methodsIncludingParentsSortedCache.getUnchecked(clazz);
  }

  private static ImmutableList<Method> calculateMethodsIncludingParentsSorted(Class<?> clazz) {
    ImmutableList.Builder<Method> resultBuilder = ImmutableList.builder();
    while (clazz != null) {
      resultBuilder.add(clazz.getDeclaredMethods());
      clazz = clazz.getSuperclass();
    }
    // Because getDeclaredMethods()'s order is not specified, there is the theoretical possibility
    // that the order of methods is unstable. To partly fix this, we sort the result based on method
    // name. This is still not perfect because of method overloading, but that should be
    // sufficiently rare for test names.
    return ImmutableList.sortedCopyOf(
        Ordering.natural().onResultOf(Method::getName), resultBuilder.build());
  }

  private static ImmutableList<Class<?>> listWithParents(Class<?> clazz) {
    ImmutableList.Builder<Class<?>> resultBuilder = ImmutableList.builder();

    Class<?> currentClass = clazz;
    while (currentClass != null) {
      resultBuilder.add(currentClass);
      currentClass = currentClass.getSuperclass();
    }

    return resultBuilder.build();
  }

  /**
   * Cache key for {@link #parameterValuesCache}. Includes {@code enclosingTestClasses} because an
   * inherited JUnit5 {@code @Nested} class can be executed inside multiple distinct outer test
   * classes with different {@code @TestParameter} fields.
   */
  @AutoValue
  abstract static class ParameterValuesCacheKey {
    abstract Method method();

    abstract Class<?> testClass();

    abstract ImmutableList<Class<?>> enclosingTestClasses();

    static ParameterValuesCacheKey create(
        Method method, Class<?> testClass, ImmutableList<Class<?>> enclosingTestClasses) {
      return new AutoValue_TestParameterMethodProcessor_ParameterValuesCacheKey(
          method, testClass, enclosingTestClasses);
    }
  }

  /** The origin of an annotation type. */
  enum Origin {
    FIELD,
    METHOD_PARAMETER,
    CONSTRUCTOR_PARAMETER,
  }

  /** Class to hold a single parameter value and its metadata. */
  @AutoValue
  abstract static class TestParameterValueHolder implements Serializable {

    private static final long serialVersionUID = -2694196563712540762L;

    /** Origin of the {@link TestParameter} annotation. */
    abstract Origin origin();

    /**
     * The concrete test or enclosing class whose instance owns this field, if {@link #origin()} is
     * {@link Origin#FIELD}. This is only relevant for JUnit5 {@code @Nested} test classes, where
     * fields may belong to an enclosing outer class rather than the nested test class itself.
     */
    abstract Optional<Class<?>> fieldOwnerClass();

    /** The value used for the test as defined by the @TestParameter annotation. */
    abstract TestParameterValue wrappedValue();

    /** The index of this value in the list of all possible values for this parameter. */
    abstract int valueIndex();

    /**
     * The name of the parameter or field that is being annotated. Can be absent if the annotation
     * is on a parameter and Java was not compiled with the -parameters flag.
     */
    abstract Optional<String> paramName();

    /**
     * Returns {@link #wrappedValue()} without the {@link TestParameterValue} wrapper if it exists.
     */
    @Nullable
    Object unwrappedValue() {
      return wrappedValue().getWrappedValue();
    }

    /**
     * Returns a String that represents this value and is fit for use in a test name (between
     * brackets).
     *
     * <p>Memoized because the same holder is shared by every combination that contains this value.
     */
    @Memoized
    String toTestNameString() {
      return ParameterValueParsing.formatTestNameString(paramName(), wrappedValue());
    }

    public static TestParameterValueHolder create(
        Origin origin,
        Optional<Class<?>> fieldOwnerClass,
        TestParameterValue wrappedValue,
        int valueIndex,
        Optional<String> paramName) {
      checkArgument(
          origin == Origin.FIELD ? fieldOwnerClass.isPresent() : !fieldOwnerClass.isPresent());
      return new AutoValue_TestParameterMethodProcessor_TestParameterValueHolder(
          origin, fieldOwnerClass, wrappedValue, valueIndex, paramName);
    }
  }

  /** Class to hold an annotation type and metadata about the annotated parameter. */
  @AutoValue
  abstract static class AnnotationWithMetadata implements Serializable {

    /** The @TestParameter annotation instance. */
    abstract TestParameter annotation();

    /** The generic type of the parameter or field that is being annotated. */
    abstract Type paramType();

    /**
     * The name of the parameter or field that is being annotated. Can be absent if the annotation
     * is on a parameter and Java was not compiled with the -parameters flag.
     */
    abstract Optional<String> paramName();

    /** A value class that contains extra information about the context of this parameter. */
    abstract GenericParameterContext context();

    /** The class of the parameter or field that is being annotated. */
    Class<?> paramRawType() {
      return TypeToken.of(paramType()).getRawType();
    }

    public static AnnotationWithMetadata withMetadata(
        TestParameter annotation,
        Type paramType,
        Optional<String> paramName,
        GenericParameterContext context) {
      return new AutoValue_TestParameterMethodProcessor_AnnotationWithMetadata(
          annotation, paramType, paramName, context);
    }

    public static AnnotationWithMetadata fromAnnotatedParameter(
        JavaCompatibilityParameter parameter, Class<?> testClass) {
      TestParameter annotation = parameter.getAnnotation(TestParameter.class);
      checkNotNull(annotation, "Parameter %s is not annotated with @TestParameter", parameter);
      return AnnotationWithMetadata.withMetadata(
          annotation,
          parameter.getParameterizedType(),
          parameter.maybeGetName(),
          GenericParameterContext.create(parameter, testClass));
    }

    // Prevent anyone relying on equals() and hashCode() so that it remains possible to add fields
    // to this class without breaking existing code.
    @Override
    public final boolean equals(Object other) {
      throw new UnsupportedOperationException("Equality is not supported");
    }

    @Override
    public final int hashCode() {
      throw new UnsupportedOperationException("hashCode() is not supported");
    }
  }

  /**
   * This mechanism is a workaround to be able to store the annotation values in the annotation list
   * of the {@link TestInfo}, since we cannot carry other information through the test runner.
   */
  @Retention(RUNTIME)
  @interface TestIndexHolder {

    /** The index of the test method in {@code getMethodsIncludingParentsSorted(testClass)} */
    int methodIndex();

    /**
     * The index of the set of parameters to run the test method with in the list produced by {@link
     * #getParameterValuesForMethod}.
     */
    int parametersIndex();

    /**
     * The full name of the test class. Only used for verifying that assumptions about the above
     * indices are valid.
     */
    String testClassName();
  }

  /** Factory for {@link TestIndexHolder}. */
  static class TestIndexHolderFactory {
    @AutoAnnotation
    static TestIndexHolder create(int methodIndex, int parametersIndex, String testClassName) {
      return new AutoAnnotation_TestParameterMethodProcessor_TestIndexHolderFactory_create(
          methodIndex, parametersIndex, testClassName);
    }

    private TestIndexHolderFactory() {}
  }
}
