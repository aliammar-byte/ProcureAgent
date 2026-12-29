<template>
  <section class="hero">
    <div class="hero-copy">
      <p class="eyebrow">Procurement workspace</p>
      <h1>From purchase request to clear decision.</h1>
      <p class="lead">Organize requisitions, keep decisions traceable, and build a reliable procurement process in one workspace.</p>
      <div class="actions"><RouterLink class="button" to="/register">Create a workspace</RouterLink><RouterLink class="button secondary" to="/login">Log in</RouterLink></div>
    </div>
    <div class="hero-panel" aria-label="Example procurement process">
      <p class="panel-label">PROCUREMENT FLOW</p>
      <div class="flow-step"><b>01</b><span>Describe the need</span></div>
      <div class="flow-step"><b>02</b><span>Review the request</span></div>
      <div class="flow-step"><b>03</b><span>Track the decision</span></div>
      <p class="panel-note">The current release supports requisition drafts and submission. Additional workflows are in development.</p>
    </div>
  </section>
</template>
