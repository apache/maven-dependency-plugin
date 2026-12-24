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

import java.util.LinkedHashSet;
import java.util.Set;

import org.apache.maven.artifact.Artifact;
import org.apache.maven.artifact.resolver.filter.ScopeArtifactFilter;
import org.apache.maven.shared.artifact.filter.collection.ArtifactFilterException;
import org.apache.maven.shared.artifact.filter.collection.ScopeFilter;

/**
 * A {@link ScopeFilter} that also accepts {@link Artifact#SCOPE_COMPILE_PLUS_RUNTIME}, which covers the compile,
 * provided, system and runtime scopes. As for the other scopes, the exclusion is ignored if there is an inclusion.
 *
 * @since 3.12.0
 */
public class CompilePlusRuntimeScopeFilter extends ScopeFilter {

    /**
     * @param includeScope the scope to include, may be {@code null} or empty
     * @param excludeScope the scope to exclude, may be {@code null} or empty
     */
    public CompilePlusRuntimeScopeFilter(String includeScope, String excludeScope) {
        super(includeScope, excludeScope);
    }

    @Override
    public Set<Artifact> filter(Set<Artifact> artifacts) throws ArtifactFilterException {
        boolean including = getIncludeScope() != null && !getIncludeScope().isEmpty();
        if (!Artifact.SCOPE_COMPILE_PLUS_RUNTIME.equals(including ? getIncludeScope() : getExcludeScope())) {
            return super.filter(artifacts);
        }

        ScopeArtifactFilter scope = new ScopeArtifactFilter(Artifact.SCOPE_COMPILE_PLUS_RUNTIME);
        Set<Artifact> results = new LinkedHashSet<>();
        for (Artifact artifact : artifacts) {
            if (scope.include(artifact) == including) {
                results.add(artifact);
            }
        }
        return results;
    }
}
