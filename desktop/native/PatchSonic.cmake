# SPDX-License-Identifier: GPL-3.0-or-later
# Sonic release-0.2.0 (Apache-2.0) stereo resampler fix. Upstream newer
# versions use a channel-scaled frame offset in adjustRate as well.
# Fail closed if the pinned source changes instead of silently shipping
# the broken resampler or applying an ambiguous replacement.
function(prism_patch_sonic input output)
  file(READ "${input}" source)
  set(old "in = stream->pitchBuffer + position;")
  set(new "in = stream->pitchBuffer + position * numChannels;")
  string(FIND "${source}" "${old}" first)
  if(first LESS 0)
    message(FATAL_ERROR "Missing Sonic 0.2.0 stereo-stride patch site")
  endif()
  string(LENGTH "${old}" old_length)
  math(EXPR next "${first} + ${old_length}")
  string(SUBSTRING "${source}" ${next} -1 tail)
  string(FIND "${tail}" "${old}" duplicate)
  if(NOT duplicate EQUAL -1)
    message(FATAL_ERROR "Multiple Sonic 0.2.0 stereo-stride patch sites")
  endif()
  string(REPLACE "${old}" "${new}" patched "${source}")
  get_filename_component(dir "${output}" DIRECTORY)
  file(MAKE_DIRECTORY "${dir}")
  file(WRITE "${output}" "${patched}")
  message(STATUS "Applied Sonic 0.2.0 interleaved-frame stride correction")
endfunction()
