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
import java.util.Set;
import java.util.stream.Collectors;

import org.apache.maven.artifact.Artifact;
import org.apache.maven.plugin.testing.stubs.ArtifactStub;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TestDeclaredScopeFilter {

    @ParameterizedTest
    @CsvSource(
            value = {
                "|test|compile,provided,system,runtime,runtime-extra",
                "runtime||runtime",
                "provided,runtime||provided,runtime",
                "provided,runtime|provided|runtime",
                "||compile,provided,system,runtime,test,runtime-extra",
                "test||test"
            },
            delimiter = '|')
    void exactScopes(String include, String exclude, String expected) {
        Set<Artifact> artifacts = new LinkedHashSet<>();
        for (String scope : Arrays.asList("compile", "provided", "system", "runtime", "test", "runtime-extra")) {
            ArtifactStub artifact = new ArtifactStub();
            artifact.setGroupId("org.example");
            artifact.setArtifactId(scope);
            artifact.setVersion("1.0");
            artifact.setScope(scope);
            artifacts.add(artifact);
        }

        Set<String> actual = new DeclaredScopeFilter(include, exclude)
                .filter(artifacts).stream()
                        .map(Artifact::getScope)
                        .collect(Collectors.toCollection(LinkedHashSet::new));

        assertEquals(new LinkedHashSet<>(Arrays.asList(expected.split(","))), actual);
    }
}
