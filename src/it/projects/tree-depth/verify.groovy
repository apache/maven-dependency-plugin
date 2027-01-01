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

import groovy.json.JsonSlurper

import static org.assertj.core.api.Assertions.assertThat

def root = "org.apache.maven.plugins.dependency.its:tree-depth:jar:1.0-SNAPSHOT"
def lines = { String name -> new File(basedir, "target/${name}").readLines() }

def direct = [
        root,
        "+- org.apache.maven.its.dependency:get-classpath-lib:jar:1.0:compile",
        "\\- org.apache.maven.its.dependency:tree-sizes-leaf:jar:1.0:compile"]
assertThat(lines("depth1.txt")).containsExactlyElementsOf(direct)
assertThat(lines("verbose.txt")).containsExactlyElementsOf(direct)
assertThat(lines("depth0.txt")).containsExactly(root)

// get-classpath-lib-leaf, on the third level, is cut
assertThat(lines("depth2.txt")).containsExactly(
        root,
        "+- org.apache.maven.its.dependency:get-classpath-lib:jar:1.0:compile",
        "|  +- org.apache.maven.its.dependency:get-classpath-lib-dep:jar:1.0:compile",
        "|  \\- org.apache.maven.its.dependency:get-classpath-lib-runtime:jar:1.0:runtime",
        "\\- org.apache.maven.its.dependency:tree-sizes-leaf:jar:1.0:compile")

def json = new JsonSlurper().parse(new File(basedir, "target/depth2.json"))
assertThat(json.children*.artifactId).containsExactly("get-classpath-lib", "tree-sizes-leaf")
assertThat(json.children[0].children*.artifactId).containsExactly("get-classpath-lib-dep", "get-classpath-lib-runtime")
assertThat(json.children[0].children[0]).doesNotContainKey("children")

return true
