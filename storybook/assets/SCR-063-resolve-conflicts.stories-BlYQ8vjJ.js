import{n as e}from"./rolldown-runtime-Dxh6kD9_.js";import{Fc as t,Pc as n,br as r,rt as i,tt as a,xr as o}from"./iframe-CgnHXp3Q.js";import{n as s,t as c}from"./AppHeader-7IKzzbpl.js";import{_ as l,f as u,i as d,m as f,p,s as m,u as h}from"./solutions-vPnb6jN_.js";import{n as g,t as _}from"./SolutionPage-uaE_huoB.js";import{n as v,t as y}from"./DeltaMergeDialog-DqQ6l9BR.js";var b,x,S,C,w,T,E,D,O,k,A;function j(){return(j=e((()=>{n(),o(),s(),v(),g(),a(),f(),t(),{expect:b,userEvent:x,within:S}=__STORYBOOK_MODULE_TEST__,C=[p(h.id),p(h.id,{field:`fd000000-0000-4000-8000-000000000001`,label:`Owner`,dataType:`string`,before:`IT`,current:`Finance`,after:`Sales`})],w={title:`Screens/SCR-063 Resolve conflicts`,component:y},T={render:()=>({components:{AppHeader:c,DeltaMergeDialog:y,UModal:r},setup:()=>(i.me=m,i.loaded=!0,{fetchFn:l({me:m,deltas:[...d,h],goLiveConflicts:C}).fetch,id:u[0].id,conflicts:C}),template:`
      <AppHeader :fetch-fn="fetchFn" />
      <UModal :open="true" title="Resolve conflicts">
        <template #body>
          <DeltaMergeDialog :solution-id="id" :conflicts="conflicts" :fetch-fn="fetchFn" />
        </template>
      </UModal>`}),play:async({canvasElement:e})=>{let t=S(e.ownerDocument.body);await b(await t.findByText(`Keep the current value: 15`)).toBeInTheDocument(),await b(t.getByRole(`button`,{name:`Apply`})).toBeDisabled()}},E={render:()=>({components:{AppHeader:c,SolutionPage:_},setup:()=>(i.me=m,i.loaded=!0,{fetchFn:l({me:m,deltas:[...d,h],goLiveConflicts:C}).fetch,id:u[0].id}),template:`
      <AppHeader :fetch-fn="fetchFn" />
      <SolutionPage :id="id" :fetch-fn="fetchFn" />`}),play:async({canvasElement:e})=>{let t=S(e),n=S(e.ownerDocument.body);await x.click(await t.findByRole(`button`,{name:`Go live`})),await b(await n.findByText(`Resolve conflicts`)).toBeInTheDocument(),await b(n.getByRole(`button`,{name:`Apply`})).toBeDisabled()}},D=p(h.id,{kind:`not-in-metamodel`,field:`fd000000-0000-4000-8000-000000000007`,label:`Cost Center`,dataType:`string`,before:null,current:null,after:`CC-100`}),O={render:()=>({components:{AppHeader:c,DeltaMergeDialog:y,UModal:r},setup:()=>(i.me=m,i.loaded=!0,{fetchFn:l({me:m,deltas:[...d,h],goLiveConflicts:[D]}).fetch,id:u[0].id,conflicts:[D]}),template:`
      <AppHeader :fetch-fn="fetchFn" />
      <UModal :open="true" title="Resolve conflicts">
        <template #body>
          <DeltaMergeDialog :solution-id="id" :conflicts="conflicts" :fetch-fn="fetchFn" />
        </template>
      </UModal>`}),play:async({canvasElement:e})=>{let t=S(e.ownerDocument.body);await b(await t.findByText(`Resolve later as an open issue`)).toBeInTheDocument(),await b(t.getByRole(`button`,{name:`Apply`})).toBeEnabled()}},k={render:()=>({components:{AppHeader:c,DeltaMergeDialog:y,UModal:r},setup:()=>(i.me=m,i.loaded=!0,{fetchFn:l({me:m,deltas:[...d,structuredClone(h)],goLiveConflicts:C,staleOnce:!0}).fetch,id:u[0].id,conflicts:C}),template:`
      <AppHeader :fetch-fn="fetchFn" />
      <UModal :open="true" title="Resolve conflicts">
        <template #body>
          <DeltaMergeDialog :solution-id="id" :conflicts="conflicts" :fetch-fn="fetchFn" />
        </template>
      </UModal>`}),play:async({canvasElement:e})=>{let t=S(e.ownerDocument.body);await x.click(await t.findByTestId(`merge-choice-${C[0].field}`).then(e=>S(e).getAllByRole(`radio`)[0])),await x.click(await t.findByTestId(`merge-choice-${C[1].field}`).then(e=>S(e).getAllByRole(`radio`)[0])),await x.click(t.getByRole(`button`,{name:`Apply`})),await b(await t.findByTestId(`stale-version-notice`)).toHaveTextContent(`Changed by someone else meanwhile`),await b(t.getByRole(`button`,{name:`Reload`})).toBeInTheDocument()}},A=[`Conflicts`,`FromTheGoLive`,`SnapshotValue`,`StaleVersion`]})))()}j();export{T as Conflicts,E as FromTheGoLive,O as SnapshotValue,k as StaleVersion,A as __namedExportsOrder,w as default};