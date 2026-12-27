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

def resolved = new File(basedir, "target/resolved.txt").text
assert resolved.contains("system-file:jar:1.0")
assert resolved.contains("resolve-plugins-dep-parent:pom:1.0")
assert resolved.contains("resolve-plugins-parent:pom:1.0")

assert new File(basedir, "target/parents/system-file-1.0.jar").isFile()
assert new File(basedir, "target/parents/resolve-plugins-dep-parent-1.0.pom").isFile()
assert new File(basedir, "target/parents/resolve-plugins-parent-1.0.pom").isFile()

assert new File(basedir, "target/boms/system-file-1.0.jar").isFile()

return true
