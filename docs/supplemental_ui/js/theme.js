/*
 * The light and dark themes. A visitor gets the one their computer uses, until they choose with the button at the top.
 *
 * A screenshot that has a picture for each theme is written in the pages as its light one, "name-light.png":
 * tools/docs-media always makes "name-dark.png" beside it, and it is shown instead in the dark theme. Other pictures, and
 * the pages of older versions, which only have one of each, are left as they are.
 */
;(function () {
  'use strict'
  var root = document.documentElement
  var system = window.matchMedia('(prefers-color-scheme: dark)')

  function chosen () {
    try { return window.localStorage.getItem('docs-theme') } catch (e) { return null }
  }

  function isDark () {
    var choice = chosen()
    return choice ? choice === 'dark' : system.matches
  }

  function showPictures (dark) {
    var from = dark ? '-light.png' : '-dark.png'
    var to = dark ? '-dark.png' : '-light.png'
    document.querySelectorAll('.doc img[src$="' + from + '"]').forEach(function (image) {
      image.src = image.getAttribute('src').slice(0, -from.length) + to
    })
  }

  function show () {
    var dark = isDark()
    root.classList.toggle('dark', dark)
    if (!button) return // the page is still arriving
    button.textContent = dark ? 'Light mode' : 'Dark mode'
    showPictures(dark)
  }

  var button
  show() // at once, so a dark page never flashes white
  document.addEventListener('DOMContentLoaded', function () {
    var bar = document.querySelector('.navbar-end')
    button = document.createElement('button')
    button.type = 'button'
    button.className = 'theme-toggle'
    button.addEventListener('click', function () {
      try { window.localStorage.setItem('docs-theme', isDark() ? 'light' : 'dark') } catch (e) { /* only for this page */ }
      show()
    })
    if (bar) bar.appendChild(button)
    show()
  })
  system.addEventListener('change', show)
})()
