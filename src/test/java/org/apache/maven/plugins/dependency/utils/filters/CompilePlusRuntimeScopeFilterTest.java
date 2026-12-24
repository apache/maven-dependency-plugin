/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */
package org.apache.maven.plugins.dependency.utils.filters;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.apache.maven.artifact.Artifact;
import org.apache.maven.plugin.testing.stubs.ArtifactStub;
import org.apache.maven.shared.artifact.filter.collection.ArtifactFilterException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CompilePlusRuntimeScopeFilterTest {

    @ParameterizedTest
    @CsvSource(
            value = {
                "compile+runtime||compile,provided,system,runtime",
                "|compile+runtime|test",
                "compile+runtime|runtime|compile,provided,system,runtime",
                "runtime|compile+runtime|compile,runtime",
                "compile||compile,provided,system",
                "|provided|compile,system,runtime,test",
                "||compile,provided,system,runtime,test"
            },
            delimiter = '|')
    void selectsScopes(String include, String exclude, String expected) throws Exception {
        List<String> selected = new CompilePlusRuntimeScopeFilter(include, exclude)
                .filter(artifacts()).stream().map(Artifact::getScope).collect(Collectors.toList());

        assertEquals(Arrays.asList(expected.split(",")), selected);
    }

    @Test
    void otherCombinationsStayInvalid() {
        assertThrows(
                ArtifactFilterException.class,
                () -> new CompilePlusRuntimeScopeFilter("compile,runtime", null).filter(artifacts()));
    }

    private static Set<Artifact> artifacts() {
        Set<Artifact> artifacts = new LinkedHashSet<>();
        for (String scope : Arrays.asList("compile", "provided", "system", "runtime", "test")) {
            ArtifactStub artifact = new ArtifactStub();
            artifact.setGroupId("org.example");
            artifact.setArtifactId(scope);
            artifact.setVersion("1.0");
            artifact.setScope(scope);
            artifacts.add(artifact);
        }
        return artifacts;
    }
}
